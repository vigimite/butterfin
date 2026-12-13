mod migrations;

use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::Path;
use std::sync::Mutex;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};
use uuid::Uuid;

use crate::domain::presentation::{
    DEFAULT_IDLE_TIMEOUT_MINUTES, DEFAULT_SEEK_BACK_SECONDS, DEFAULT_SEEK_FORWARD_SECONDS,
    is_valid_audio_offset_ms, is_valid_idle_timeout_minutes, is_valid_seek_interval,
};
use crate::domain::{
    AccentPalette, ActiveSession, AppSettings, AudioNormalizationMode, ButterfinError,
    DateFormatPreference, DownloadDeleteQuery, DownloadFailureReason, DownloadQuality,
    DownloadStatus, DownloadSummaryRow, DownloadTransferProgress, HomeFeed, HomeLayoutPreferences,
    ItemSubtitle, LibraryViewPreferences, LocalStore, MatchFrameRateMode, MediaKind,
    OfflineItemSnapshot, PendingPlaybackReport, ReconcileDownloadRow, SavedAccount, SavedServer,
    SegmentSkipMode, SegmentSkipPreferences, SeriesSubtitlePreference, SeriesTrackPreference,
    ServerEndpoints, ServerUrl, StartupBehavior, StoredAccountPin, StoredDownload,
    SubtitleBackground, SubtitleColor, SubtitleEdge, SubtitlePosition, SubtitleSize, SubtitleStyle,
    TimeFormatPreference, normalize_language_code, resolve_endpoint_kind, rewrite_url_base,
    unix_timestamp_millis,
};

const DEVICE_ID_KEY: &str = "device_id";
const ACTIVE_ACCOUNT_ID_KEY: &str = "active_account_id";
const ACCENT_PALETTE_KEY: &str = "accent_palette";
const MAX_BITRATE_BPS_KEY: &str = "max_bitrate_bps";
const SEEK_BACK_SECONDS_KEY: &str = "seek_back_seconds";
const SEEK_FORWARD_SECONDS_KEY: &str = "seek_forward_seconds";
const SUBTITLE_SIZE_KEY: &str = "subtitle_size";
const SUBTITLE_COLOR_KEY: &str = "subtitle_color";
const SUBTITLE_BACKGROUND_KEY: &str = "subtitle_background";
const SUBTITLE_EDGE_KEY: &str = "subtitle_edge";
const SUBTITLE_POSITION_KEY: &str = "subtitle_position";
const SEGMENT_SKIP_INTRO_KEY: &str = "segment_skip_intro";
const SEGMENT_SKIP_RECAP_KEY: &str = "segment_skip_recap";
const SEGMENT_SKIP_OUTRO_KEY: &str = "segment_skip_outro";
const SEGMENT_SKIP_PREVIEW_KEY: &str = "segment_skip_preview";
const SEGMENT_SKIP_COMMERCIAL_KEY: &str = "segment_skip_commercial";
const AUTO_PLAY_NEXT_EPISODE_KEY: &str = "auto_play_next_episode";
const IDLE_TIMEOUT_MINUTES_KEY: &str = "idle_timeout_minutes";
const IDLE_TIMEOUT_OFF_VALUE: &str = "off";
const STARTUP_BEHAVIOR_KEY: &str = "startup_behavior";
const MATCH_FRAME_RATE_MODE_KEY: &str = "match_frame_rate_mode";
const AUDIO_OFFSET_MS_KEY: &str = "audio_offset_ms";
const AUDIO_NORMALIZATION_MODE_KEY: &str = "audio_normalization_mode";
const TIME_FORMAT_KEY: &str = "time_format";
const DATE_FORMAT_KEY: &str = "date_format";
const DOWNLOAD_QUALITY_KEY: &str = "download_quality";
const DOWNLOAD_WIFI_ONLY_KEY: &str = "download_wifi_only";
const DELETE_DOWNLOAD_AFTER_WATCHING_KEY: &str = "delete_download_after_watching";
const MAX_HOME_CACHE_ENTRIES: i64 = 16;

const DOWNLOAD_SELECT_COLUMNS: &str = "
    download_id, account_id, item_id, media_source_id, media_kind, series_id, series_name,
    season_id, season_number, episode_number, title, quality_preset, audio_stream_index,
    burn_in_subtitle_index, status, failure_reason, bytes_downloaded, estimated_total_bytes,
    etag, media_rel_path, has_poster, metadata_json, resume_position_ms, is_played,
    created_at_ms, updated_at_ms
";

const DOWNLOAD_SUMMARY_COLUMNS: &str = "
    download_id, item_id, media_kind, title, subtitle_json, series_id, series_name,
    season_number, episode_number, quality_preset, status, failure_reason, bytes_downloaded,
    estimated_total_bytes, has_poster, resume_position_ms
";

struct StoreState {
    conn: Connection,
    cached_settings: Option<AppSettings>,
    cached_session: Option<Option<ActiveSession>>,
}

pub(crate) struct SqliteStore {
    state: Mutex<StoreState>,
}

impl SqliteStore {
    pub(crate) fn open(data_dir: &str) -> Result<Self, ButterfinError> {
        let dir = Path::new(data_dir);
        fs::create_dir_all(dir).map_err(|e| ButterfinError::Storage {
            reason: format!("create data dir: {e}"),
        })?;

        let db_path = dir.join("butterfin.db");
        let mut conn = Connection::open(db_path).map_err(storage_err)?;
        conn.busy_timeout(Duration::from_secs(5))
            .map_err(storage_err)?;
        enable_wal_mode(&conn)?;
        conn.pragma_update(None, "synchronous", "NORMAL")
            .map_err(storage_err)?;
        conn.pragma_update(None, "foreign_keys", "ON")
            .map_err(storage_err)?;
        migrations::apply(&mut conn)?;

        Ok(Self {
            state: Mutex::new(StoreState {
                conn,
                cached_settings: None,
                cached_session: None,
            }),
        })
    }

    fn lock(&self) -> Result<std::sync::MutexGuard<'_, StoreState>, ButterfinError> {
        self.state.lock().map_err(|_| ButterfinError::Storage {
            reason: "database lock poisoned".into(),
        })
    }

    fn rewrite_home_cache_unlocked(
        &self,
        server_id: &str,
        new_base: &str,
        snapshot: HomeCacheRewriteSnapshot,
    ) -> Result<(), ButterfinError> {
        if snapshot.rows.is_empty() {
            return Ok(());
        }
        let rewritten = prepare_rewritten_home_cache_entries(snapshot, new_base)?;
        if rewritten.is_empty() {
            return Ok(());
        }

        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let current_url: Option<String> = tx
            .query_row(
                "SELECT server_url FROM servers WHERE server_id = ?1",
                params![server_id],
                |row| row.get(0),
            )
            .optional()
            .map_err(storage_err)?;
        if current_url.as_deref() != Some(new_base) {
            return Ok(());
        }
        {
            let mut update_stmt = tx
                .prepare_cached(
                    "UPDATE home_cache
                     SET payload_json = ?1
                     WHERE cache_key = ?2 AND payload_json = ?3",
                )
                .map_err(storage_err)?;
            for (cache_key, original_json, updated_json) in rewritten {
                update_stmt
                    .execute(params![updated_json, cache_key, original_json])
                    .map_err(storage_err)?;
            }
        }
        tx.commit().map_err(storage_err)
    }

    #[cfg(test)]
    fn save_home_cache(&self, cache_key: &str, feed: &HomeFeed) -> Result<(), ButterfinError> {
        let json = serde_json::to_string(feed).map_err(|e| ButterfinError::Storage {
            reason: format!("serialize home cache: {e}"),
        })?;

        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        upsert_home_cache_entry(&tx, cache_key, &json)?;
        tx.commit().map_err(storage_err)
    }
}

impl LocalStore for SqliteStore {
    fn device_id(&self) -> Result<String, ButterfinError> {
        let state = self.lock()?;
        if let Some(id) = meta_value(&state.conn, DEVICE_ID_KEY)? {
            return Ok(id);
        }

        let created = Uuid::new_v4().to_string();
        state
            .conn
            .execute(
                "INSERT INTO meta (key, value) VALUES (?1, ?2)",
                params![DEVICE_ID_KEY, created],
            )
            .map_err(storage_err)?;
        Ok(created)
    }

    fn session(&self) -> Result<Option<ActiveSession>, ButterfinError> {
        let mut state = self.lock()?;
        if let Some(ref cached) = state.cached_session {
            return Ok(cached.clone());
        }
        let session = load_active_session(&state.conn)?;
        state.cached_session = Some(session.clone());
        Ok(session)
    }

    fn saved_accounts(&self) -> Result<Vec<SavedAccount>, ButterfinError> {
        let state = self.lock()?;
        let active_id = meta_value(&state.conn, ACTIVE_ACCOUNT_ID_KEY)?;
        let mut stmt = state
            .conn
            .prepare_cached(
                "SELECT
                    a.account_id,
                    a.server_id,
                    s.server_name,
                    s.server_url,
                    a.user_id,
                    a.username,
                    a.avatar_url,
                    a.pin_hash,
                    a.pin_salt
                 FROM accounts a
                 INNER JOIN servers s ON s.server_id = a.server_id
                 ORDER BY a.last_used_at DESC, a.username ASC, a.account_id ASC",
            )
            .map_err(storage_err)?;
        let rows = stmt
            .query_map([], |row| {
                let account_id: String = row.get(0)?;
                let pin_hash: Option<String> = row.get(7)?;
                let pin_salt: Option<String> = row.get(8)?;
                Ok(SavedAccount {
                    is_active: active_id.as_deref() == Some(account_id.as_str()),
                    account_id,
                    server_id: row.get(1)?,
                    server_name: row.get(2)?,
                    server_url: row.get(3)?,
                    user_id: row.get(4)?,
                    username: row.get(5)?,
                    avatar_url: row.get(6)?,
                    has_pin: has_stored_pin(&pin_hash, &pin_salt),
                })
            })
            .map_err(storage_err)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(storage_err)
    }

    fn saved_servers(&self) -> Result<Vec<SavedServer>, ButterfinError> {
        let state = self.lock()?;
        let mut stmt = state
            .conn
            .prepare_cached(
                "SELECT server_id, server_name, server_url, local_url, remote_url
                 FROM servers
                 ORDER BY last_used_at DESC, server_name ASC, server_id ASC",
            )
            .map_err(storage_err)?;
        let raw_rows = stmt
            .query_map([], read_saved_server_row)
            .map_err(storage_err)?
            .collect::<Result<Vec<_>, _>>()
            .map_err(storage_err)?;
        raw_rows.into_iter().map(row_to_saved_server).collect()
    }

    fn saved_server(&self, server_id: &str) -> Result<Option<SavedServer>, ButterfinError> {
        let state = self.lock()?;
        let mut stmt = state
            .conn
            .prepare_cached(
                "SELECT server_id, server_name, server_url, local_url, remote_url
                 FROM servers
                 WHERE server_id = ?1",
            )
            .map_err(storage_err)?;
        let row = stmt
            .query_row(params![server_id], read_saved_server_row)
            .optional()
            .map_err(storage_err)?;
        row.map(row_to_saved_server).transpose()
    }

    fn account_session(&self, account_id: &str) -> Result<Option<ActiveSession>, ButterfinError> {
        let state = self.lock()?;
        if let Some(Some(ref active)) = state.cached_session
            && active.account_id == account_id
        {
            return Ok(Some(active.clone()));
        }
        load_account_session(&state.conn, account_id)
    }

    fn account_pin(&self, account_id: &str) -> Result<Option<StoredAccountPin>, ButterfinError> {
        let state = self.lock()?;
        let row: Option<(Option<String>, Option<String>)> = state
            .conn
            .query_row(
                "SELECT pin_hash, pin_salt FROM accounts WHERE account_id = ?1",
                params![account_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()
            .map_err(storage_err)?;
        let Some((pin_hash, pin_salt)) = row else {
            return Err(ButterfinError::InvalidInput {
                reason: format!("unknown account: {account_id}"),
            });
        };
        Ok(match (pin_hash, pin_salt) {
            (Some(hash_hex), Some(salt_hex)) if !hash_hex.is_empty() && !salt_hex.is_empty() => {
                Some(StoredAccountPin { hash_hex, salt_hex })
            }
            _ => None,
        })
    }

    fn save_session(&self, session: &ActiveSession) -> Result<(), ButterfinError> {
        let pending_home_rewrite = {
            let mut state = self.lock()?;
            let tx = state
                .conn
                .transaction_with_behavior(TransactionBehavior::Immediate)
                .map_err(storage_err)?;
            let now = next_last_used_at(&tx)?;

            let existing_server = load_saved_server_row(&tx, &session.server_id)?;
            let existing_local = existing_server
                .as_ref()
                .and_then(|row| parse_optional_stored_url(row.local_url.as_deref()));
            let existing_remote = existing_server
                .as_ref()
                .and_then(|row| parse_optional_stored_url(row.remote_url.as_deref()));
            let merged = ServerEndpoints::merge_sign_in(
                session.server_url.clone(),
                existing_local.as_ref(),
                existing_remote.as_ref(),
            );

            tx.execute(
                "INSERT INTO servers (server_id, server_url, local_url, remote_url, server_name, last_used_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6)
                 ON CONFLICT(server_id) DO UPDATE SET
                    server_url = excluded.server_url,
                    local_url = excluded.local_url,
                    remote_url = excluded.remote_url,
                    server_name = excluded.server_name,
                    last_used_at = excluded.last_used_at",
                params![
                    session.server_id,
                    merged.active_url.as_str(),
                    merged.local_url.as_ref().map(ServerUrl::as_str),
                    merged.remote_url.as_ref().map(ServerUrl::as_str),
                    session.server_name,
                    now,
                ],
            )
            .map_err(storage_err)?;

            let pending_rewrite = if let Some(ref prev) = existing_server
                && prev.server_url != merged.active_url.as_str()
            {
                Some(rewrite_avatars_and_snapshot_home_cache(
                    &tx,
                    &session.server_id,
                    prev,
                    merged.active_url.as_str(),
                )?)
            } else {
                None
            };

            tx.execute(
                "INSERT INTO accounts
                    (account_id, server_id, user_id, username, avatar_url, access_token, last_used_at, pin_hash, pin_salt)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, NULL, NULL)
                 ON CONFLICT(server_id, user_id) DO UPDATE SET
                    account_id = excluded.account_id,
                    username = excluded.username,
                    avatar_url = excluded.avatar_url,
                    access_token = excluded.access_token,
                    last_used_at = excluded.last_used_at,
                    pin_hash = NULL,
                    pin_salt = NULL",
                params![
                    session.account_id,
                    session.server_id,
                    session.user_id,
                    session.username,
                    session.avatar_url,
                    session.access_token,
                    now,
                ],
            )
            .map_err(storage_err)?;

            upsert_meta(&tx, ACTIVE_ACCOUNT_ID_KEY, &session.account_id)?;
            tx.commit().map_err(storage_err)?;

            let mut stored = session.clone();
            stored.server_url = merged.active_url.clone();
            stored.local_url = merged.local_url;
            stored.remote_url = merged.remote_url;
            stored.active_endpoint_kind = merged.active_kind;
            stored.has_pin = false;
            state.cached_session = Some(Some(stored));
            pending_rewrite.map(|snapshot| (merged.active_url, snapshot))
        };

        if let Some((active_url, snapshot)) = pending_home_rewrite {
            self.rewrite_home_cache_unlocked(&session.server_id, active_url.as_str(), snapshot)?;
        }
        Ok(())
    }

    fn set_active_account(&self, account_id: &str) -> Result<ActiveSession, ButterfinError> {
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let Some(session) = load_account_session(&tx, account_id)? else {
            return Err(ButterfinError::InvalidInput {
                reason: format!("unknown account: {account_id}"),
            });
        };
        let now = next_last_used_at(&tx)?;

        tx.execute(
            "UPDATE accounts SET last_used_at = ?1 WHERE account_id = ?2",
            params![now, session.account_id],
        )
        .map_err(storage_err)?;
        tx.execute(
            "UPDATE servers SET last_used_at = ?1 WHERE server_id = ?2",
            params![now, session.server_id],
        )
        .map_err(storage_err)?;
        upsert_meta(&tx, ACTIVE_ACCOUNT_ID_KEY, &session.account_id)?;
        tx.commit().map_err(storage_err)?;

        state.cached_session = Some(Some(session.clone()));
        Ok(session)
    }

    fn update_server_endpoints(
        &self,
        server_id: &str,
        local_url: Option<&ServerUrl>,
        remote_url: Option<&ServerUrl>,
        active_url: &ServerUrl,
    ) -> Result<SavedServer, ButterfinError> {
        let (saved, pending_rewrite) = {
            let mut state = self.lock()?;
            let tx = state
                .conn
                .transaction_with_behavior(TransactionBehavior::Immediate)
                .map_err(storage_err)?;
            let Some(existing) = load_saved_server_row(&tx, server_id)? else {
                return Err(ButterfinError::InvalidInput {
                    reason: format!("unknown server: {server_id}"),
                });
            };

            tx.execute(
                "UPDATE servers
                 SET server_url = ?1, local_url = ?2, remote_url = ?3
                 WHERE server_id = ?4",
                params![
                    active_url.as_str(),
                    local_url.map(ServerUrl::as_str),
                    remote_url.map(ServerUrl::as_str),
                    server_id,
                ],
            )
            .map_err(storage_err)?;

            let pending_rewrite = if existing.server_url != active_url.as_str() {
                Some(rewrite_avatars_and_snapshot_home_cache(
                    &tx,
                    server_id,
                    &existing,
                    active_url.as_str(),
                )?)
            } else {
                None
            };
            tx.commit().map_err(storage_err)?;

            if matches!(
                &state.cached_session,
                Some(Some(active)) if active.server_id == server_id
            ) {
                let refreshed = load_active_session(&state.conn)?;
                state.cached_session = Some(refreshed);
            }

            let active_endpoint_kind = resolve_endpoint_kind(active_url, local_url, remote_url);
            (
                SavedServer {
                    server_id: existing.server_id,
                    server_name: existing.server_name,
                    server_url: active_url.as_str().to_string(),
                    local_url: local_url.map(|url| url.as_str().to_string()),
                    remote_url: remote_url.map(|url| url.as_str().to_string()),
                    active_endpoint_kind,
                },
                pending_rewrite,
            )
        };

        if let Some(snapshot) = pending_rewrite {
            self.rewrite_home_cache_unlocked(server_id, active_url.as_str(), snapshot)?;
        }
        Ok(saved)
    }

    fn set_active_server_url(
        &self,
        server_id: &str,
        active_url: &ServerUrl,
    ) -> Result<Option<ActiveSession>, ButterfinError> {
        let (active, pending_rewrite) = {
            let mut state = self.lock()?;
            let tx = state
                .conn
                .transaction_with_behavior(TransactionBehavior::Immediate)
                .map_err(storage_err)?;
            let Some(existing) = load_saved_server_row(&tx, server_id)? else {
                return Ok(None);
            };

            let target = active_url.as_str();
            let is_configured = existing.server_url == target
                || existing.local_url.as_deref() == Some(target)
                || existing.remote_url.as_deref() == Some(target);
            let pending_rewrite = if is_configured && existing.server_url != target {
                tx.execute(
                    "UPDATE servers SET server_url = ?1 WHERE server_id = ?2",
                    params![target, server_id],
                )
                .map_err(storage_err)?;
                Some(rewrite_avatars_and_snapshot_home_cache(
                    &tx, server_id, &existing, target,
                )?)
            } else {
                None
            };
            tx.commit().map_err(storage_err)?;

            let active = load_active_session(&state.conn)?;
            state.cached_session = Some(active.clone());
            (active, pending_rewrite)
        };

        if let Some(snapshot) = pending_rewrite {
            self.rewrite_home_cache_unlocked(server_id, active_url.as_str(), snapshot)?;
        }
        Ok(active)
    }

    fn set_account_pin(
        &self,
        account_id: &str,
        pin: &StoredAccountPin,
    ) -> Result<(), ButterfinError> {
        let mut state = self.lock()?;
        let updated = state
            .conn
            .execute(
                "UPDATE accounts SET pin_hash = ?1, pin_salt = ?2 WHERE account_id = ?3",
                params![pin.hash_hex, pin.salt_hex, account_id],
            )
            .map_err(storage_err)?;
        if updated == 0 {
            return Err(ButterfinError::InvalidInput {
                reason: format!("unknown account: {account_id}"),
            });
        }
        if let Some(Some(ref mut active)) = state.cached_session
            && active.account_id == account_id
        {
            active.has_pin = !pin.hash_hex.is_empty() && !pin.salt_hex.is_empty();
        }
        Ok(())
    }

    fn clear_account_pin(&self, account_id: &str) -> Result<(), ButterfinError> {
        let mut state = self.lock()?;
        let updated = state
            .conn
            .execute(
                "UPDATE accounts SET pin_hash = NULL, pin_salt = NULL WHERE account_id = ?1",
                params![account_id],
            )
            .map_err(storage_err)?;
        if updated == 0 {
            return Err(ButterfinError::InvalidInput {
                reason: format!("unknown account: {account_id}"),
            });
        }
        if let Some(Some(ref mut active)) = state.cached_session
            && active.account_id == account_id
        {
            active.has_pin = false;
        }
        Ok(())
    }

    fn remove_account(&self, account_id: &str) -> Result<(), ButterfinError> {
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let target: Option<(String, String)> = tx
            .query_row(
                "SELECT server_id, user_id FROM accounts WHERE account_id = ?1",
                params![account_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()
            .map_err(storage_err)?;

        let Some((server_id, user_id)) = target else {
            return Ok(());
        };

        tx.execute(
            "DELETE FROM accounts WHERE account_id = ?1",
            params![account_id],
        )
        .map_err(storage_err)?;

        delete_home_cache_for_user(&tx, &server_id, &user_id)?;

        tx.execute(
            "DELETE FROM library_view_preferences WHERE server_id = ?1 AND user_id = ?2",
            params![server_id, user_id],
        )
        .map_err(storage_err)?;

        let cleared_active = meta_value(&tx, ACTIVE_ACCOUNT_ID_KEY)?.as_deref() == Some(account_id);
        if cleared_active {
            tx.execute(
                "DELETE FROM meta WHERE key = ?1",
                params![ACTIVE_ACCOUNT_ID_KEY],
            )
            .map_err(storage_err)?;
        }

        tx.commit().map_err(storage_err)?;
        if cleared_active
            || matches!(
                &state.cached_session,
                Some(Some(active)) if active.account_id == account_id
            )
        {
            state.cached_session = Some(None);
        }
        Ok(())
    }

    fn remove_server(&self, server_id: &str) -> Result<Vec<ActiveSession>, ButterfinError> {
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let sessions = load_server_sessions(&tx, server_id)?;

        let active_id = meta_value(&tx, ACTIVE_ACCOUNT_ID_KEY)?;
        let clears_active = active_id
            .as_deref()
            .is_some_and(|active| sessions.iter().any(|session| session.account_id == active));

        for session in &sessions {
            delete_home_cache_for_user(&tx, server_id, &session.user_id)?;
        }

        tx.execute(
            "DELETE FROM library_view_preferences WHERE server_id = ?1",
            params![server_id],
        )
        .map_err(storage_err)?;

        if clears_active {
            tx.execute(
                "DELETE FROM meta WHERE key = ?1",
                params![ACTIVE_ACCOUNT_ID_KEY],
            )
            .map_err(storage_err)?;
        }

        tx.execute(
            "DELETE FROM servers WHERE server_id = ?1",
            params![server_id],
        )
        .map_err(storage_err)?;

        tx.commit().map_err(storage_err)?;
        if clears_active
            || matches!(
                &state.cached_session,
                Some(Some(active)) if active.server_id == server_id
            )
        {
            state.cached_session = Some(None);
        }
        Ok(sessions)
    }

    fn home_cache(&self, cache_key: &str) -> Result<Option<HomeFeed>, ButterfinError> {
        let payload: Option<String> = {
            let state = self.lock()?;
            state
                .conn
                .query_row(
                    "SELECT payload_json FROM home_cache WHERE cache_key = ?1",
                    params![cache_key],
                    |row| row.get(0),
                )
                .optional()
                .map_err(storage_err)?
        };

        match payload {
            Some(json) => {
                serde_json::from_str(&json)
                    .map(Some)
                    .map_err(|e| ButterfinError::Storage {
                        reason: format!("corrupt home cache: {e}"),
                    })
            }
            None => Ok(None),
        }
    }

    fn save_home_cache_if_current(
        &self,
        session: &ActiveSession,
        expected_layout: &HomeLayoutPreferences,
        cache_key: &str,
        feed: &HomeFeed,
    ) -> Result<bool, ButterfinError> {
        let json = serde_json::to_string(feed).map_err(|e| ButterfinError::Storage {
            reason: format!("serialize home cache: {e}"),
        })?;

        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let session_matches = load_account_session(&tx, &session.account_id)?.is_some_and(|cur| {
            cur.access_token == session.access_token && cur.server_url == session.server_url
        });
        if !session_matches {
            return Ok(false);
        }
        let stored_layout_json: Option<String> = tx
            .query_row(
                "SELECT layout_json FROM home_layout_preferences WHERE account_id = ?1",
                params![session.account_id],
                |row| row.get(0),
            )
            .optional()
            .map_err(storage_err)?;
        let stored_layout = stored_layout_json
            .and_then(|raw| serde_json::from_str::<HomeLayoutPreferences>(&raw).ok())
            .unwrap_or_default();
        if stored_layout != *expected_layout {
            return Ok(false);
        }
        upsert_home_cache_entry(&tx, cache_key, &json)?;
        tx.commit().map_err(storage_err)?;
        Ok(true)
    }

    fn settings(&self) -> Result<AppSettings, ButterfinError> {
        let mut state = self.lock()?;
        if let Some(settings) = state.cached_settings {
            return Ok(settings);
        }
        let settings = load_settings(&state.conn)?;
        state.cached_settings = Some(settings);
        Ok(settings)
    }

    fn save_settings(&self, settings: &AppSettings) -> Result<(), ButterfinError> {
        let mut state = self.lock()?;
        if state.cached_settings == Some(*settings) {
            return Ok(());
        }

        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        {
            let mut upsert_stmt = tx
                .prepare_cached(
                    "INSERT INTO meta (key, value) VALUES (?1, ?2)
                     ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                )
                .map_err(storage_err)?;
            let mut delete_stmt = tx
                .prepare_cached("DELETE FROM meta WHERE key = ?1")
                .map_err(storage_err)?;

            let seek_back = settings.seek_back_seconds.to_string();
            let seek_forward = settings.seek_forward_seconds.to_string();
            let idle_timeout_buf;
            let idle_timeout = match settings.idle_timeout_minutes {
                Some(minutes) => {
                    idle_timeout_buf = minutes.to_string();
                    idle_timeout_buf.as_str()
                }
                None => IDLE_TIMEOUT_OFF_VALUE,
            };

            let entries = [
                (ACCENT_PALETTE_KEY, settings.accent.as_key()),
                (SEEK_BACK_SECONDS_KEY, seek_back.as_str()),
                (SEEK_FORWARD_SECONDS_KEY, seek_forward.as_str()),
                (SUBTITLE_SIZE_KEY, settings.subtitle_style.size.as_key()),
                (SUBTITLE_COLOR_KEY, settings.subtitle_style.color.as_key()),
                (
                    SUBTITLE_BACKGROUND_KEY,
                    settings.subtitle_style.background.as_key(),
                ),
                (SUBTITLE_EDGE_KEY, settings.subtitle_style.edge.as_key()),
                (
                    SUBTITLE_POSITION_KEY,
                    settings.subtitle_style.position.as_key(),
                ),
                (
                    SEGMENT_SKIP_INTRO_KEY,
                    settings.segment_skip_preferences.intro.as_key(),
                ),
                (
                    SEGMENT_SKIP_RECAP_KEY,
                    settings.segment_skip_preferences.recap.as_key(),
                ),
                (
                    SEGMENT_SKIP_OUTRO_KEY,
                    settings.segment_skip_preferences.outro.as_key(),
                ),
                (
                    SEGMENT_SKIP_PREVIEW_KEY,
                    settings.segment_skip_preferences.preview.as_key(),
                ),
                (
                    SEGMENT_SKIP_COMMERCIAL_KEY,
                    settings.segment_skip_preferences.commercial.as_key(),
                ),
                (
                    AUTO_PLAY_NEXT_EPISODE_KEY,
                    if settings.auto_play_next_episode {
                        "true"
                    } else {
                        "false"
                    },
                ),
                (IDLE_TIMEOUT_MINUTES_KEY, idle_timeout),
                (STARTUP_BEHAVIOR_KEY, settings.startup_behavior.as_key()),
                (
                    MATCH_FRAME_RATE_MODE_KEY,
                    settings.match_frame_rate_mode.as_key(),
                ),
                (
                    AUDIO_NORMALIZATION_MODE_KEY,
                    settings.audio_normalization_mode.as_key(),
                ),
                (TIME_FORMAT_KEY, settings.time_format.as_key()),
                (DATE_FORMAT_KEY, settings.date_format.as_key()),
                (DOWNLOAD_QUALITY_KEY, settings.download_quality.as_key()),
                (
                    DOWNLOAD_WIFI_ONLY_KEY,
                    if settings.download_wifi_only {
                        "true"
                    } else {
                        "false"
                    },
                ),
                (
                    DELETE_DOWNLOAD_AFTER_WATCHING_KEY,
                    if settings.delete_download_after_watching {
                        "true"
                    } else {
                        "false"
                    },
                ),
            ];
            for (key, value) in entries {
                upsert_stmt
                    .execute(params![key, value])
                    .map_err(storage_err)?;
            }

            match settings.max_bitrate_bps {
                Some(bps) => {
                    upsert_stmt
                        .execute(params![MAX_BITRATE_BPS_KEY, bps.to_string()])
                        .map_err(storage_err)?;
                }
                None => {
                    delete_stmt
                        .execute(params![MAX_BITRATE_BPS_KEY])
                        .map_err(storage_err)?;
                }
            }

            if settings.audio_offset_ms == 0 {
                delete_stmt
                    .execute(params![AUDIO_OFFSET_MS_KEY])
                    .map_err(storage_err)?;
            } else {
                upsert_stmt
                    .execute(params![
                        AUDIO_OFFSET_MS_KEY,
                        settings.audio_offset_ms.to_string()
                    ])
                    .map_err(storage_err)?;
            }
        }

        tx.commit().map_err(storage_err)?;
        state.cached_settings = Some(*settings);
        Ok(())
    }

    fn library_view_preferences(
        &self,
        server_id: &str,
        user_id: &str,
    ) -> Result<HashMap<String, LibraryViewPreferences>, ButterfinError> {
        let raw_rows: Vec<(String, String)> = {
            let state = self.lock()?;
            let mut stmt = state
                .conn
                .prepare_cached(
                    "SELECT library_id, payload_json
                     FROM library_view_preferences
                     WHERE server_id = ?1 AND user_id = ?2",
                )
                .map_err(storage_err)?;
            let rows = stmt
                .query_map(params![server_id, user_id], |row| {
                    Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?))
                })
                .map_err(storage_err)?;
            rows.collect::<Result<Vec<_>, _>>().map_err(storage_err)?
        };

        let default = LibraryViewPreferences::default();
        let mut prefs_by_id = HashMap::new();
        for (library_id, payload_json) in raw_rows {
            if library_id.is_empty() {
                continue;
            }
            let Ok(parsed) = serde_json::from_str::<LibraryViewPreferences>(&payload_json) else {
                continue;
            };
            let Ok(normalized) = parsed.normalized() else {
                continue;
            };
            if normalized != default {
                prefs_by_id.insert(library_id, normalized);
            }
        }
        Ok(prefs_by_id)
    }

    fn save_library_view_preferences(
        &self,
        server_id: &str,
        user_id: &str,
        library_id: &str,
        prefs: &LibraryViewPreferences,
    ) -> Result<(), ButterfinError> {
        if *prefs == LibraryViewPreferences::default() {
            let state = self.lock()?;
            state
                .conn
                .execute(
                    "DELETE FROM library_view_preferences
                     WHERE server_id = ?1 AND user_id = ?2 AND library_id = ?3",
                    params![server_id, user_id, library_id],
                )
                .map_err(storage_err)?;
            return Ok(());
        }
        let json = serde_json::to_string(prefs).map_err(|e| ButterfinError::Storage {
            reason: format!("serialize library view preferences: {e}"),
        })?;
        let state = self.lock()?;
        state
            .conn
            .execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES (?1, ?2, ?3, ?4)
                 ON CONFLICT(server_id, user_id, library_id) DO UPDATE SET
                    payload_json = excluded.payload_json",
                params![server_id, user_id, library_id, json],
            )
            .map_err(storage_err)?;
        Ok(())
    }

    fn has_any_series_track_preferences(&self, account_id: &str) -> Result<bool, ButterfinError> {
        let state = self.lock()?;
        let mut stmt = state
            .conn
            .prepare_cached(
                "SELECT EXISTS(SELECT 1 FROM series_track_preferences WHERE account_id = ?1)",
            )
            .map_err(storage_err)?;
        let exists: i64 = stmt
            .query_row(params![account_id], |row| row.get(0))
            .map_err(storage_err)?;
        Ok(exists != 0)
    }

    fn series_track_preference(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<Option<SeriesTrackPreference>, ButterfinError> {
        let row: Option<(Option<String>, String, Option<String>, i64)> = {
            let state = self.lock()?;
            let mut stmt = state
                .conn
                .prepare_cached(
                    "SELECT audio_language, subtitle_mode, subtitle_language, subtitle_forced
                     FROM series_track_preferences
                     WHERE account_id = ?1 AND series_id = ?2",
                )
                .map_err(storage_err)?;
            stmt.query_row(params![account_id, series_id], |row| {
                Ok((row.get(0)?, row.get(1)?, row.get(2)?, row.get(3)?))
            })
            .optional()
            .map_err(storage_err)?
        };

        let Some((raw_audio, subtitle_mode, raw_sub_lang, raw_sub_forced)) = row else {
            return Ok(None);
        };
        let audio_language = normalize_language_code(raw_audio.as_deref());
        let subtitle = match subtitle_mode.trim().to_ascii_lowercase().as_str() {
            "off" => SeriesSubtitlePreference::Off,
            "track" => match normalize_language_code(raw_sub_lang.as_deref()) {
                Some(language) => SeriesSubtitlePreference::Track {
                    language,
                    forced: raw_sub_forced != 0,
                },
                None => SeriesSubtitlePreference::Unset,
            },
            _ => SeriesSubtitlePreference::Unset,
        };
        let pref = SeriesTrackPreference {
            audio_language,
            subtitle,
        };
        Ok((!pref.is_empty()).then_some(pref))
    }

    fn save_series_track_preference(
        &self,
        account_id: &str,
        series_id: &str,
        pref: &SeriesTrackPreference,
    ) -> Result<(), ButterfinError> {
        let normalized = pref.normalized();
        if normalized.is_empty() {
            return self.clear_series_track_preference(account_id, series_id);
        }
        let (subtitle_mode, subtitle_language, subtitle_forced) = match normalized.subtitle {
            SeriesSubtitlePreference::Unset => ("none", None, 0_i64),
            SeriesSubtitlePreference::Off => ("off", None, 0_i64),
            SeriesSubtitlePreference::Track { language, forced } => {
                ("track", Some(language), i64::from(forced))
            }
        };
        let updated_at = unix_timestamp_seconds();
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        tx.execute(
            "INSERT INTO series_track_preferences
                (account_id, series_id, audio_language, subtitle_mode, subtitle_language, subtitle_forced, updated_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
             ON CONFLICT(account_id, series_id) DO UPDATE SET
                audio_language = excluded.audio_language,
                subtitle_mode = excluded.subtitle_mode,
                subtitle_language = excluded.subtitle_language,
                subtitle_forced = excluded.subtitle_forced,
                updated_at = excluded.updated_at",
            params![
                account_id,
                series_id,
                normalized.audio_language,
                subtitle_mode,
                subtitle_language,
                subtitle_forced,
                updated_at,
            ],
        )
        .map_err(storage_err)?;
        tx.commit().map_err(storage_err)
    }

    fn clear_series_track_preference(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<(), ButterfinError> {
        let state = self.lock()?;
        state
            .conn
            .execute(
                "DELETE FROM series_track_preferences
                 WHERE account_id = ?1 AND series_id = ?2",
                params![account_id, series_id],
            )
            .map_err(storage_err)?;
        Ok(())
    }

    fn home_layout_preferences(
        &self,
        account_id: &str,
    ) -> Result<Option<HomeLayoutPreferences>, ButterfinError> {
        let layout_json: Option<String> = {
            let state = self.lock()?;
            state
                .conn
                .query_row(
                    "SELECT layout_json FROM home_layout_preferences WHERE account_id = ?1",
                    params![account_id],
                    |row| row.get(0),
                )
                .optional()
                .map_err(storage_err)?
        };

        let Some(json) = layout_json else {
            return Ok(None);
        };
        Ok(serde_json::from_str::<HomeLayoutPreferences>(&json).ok())
    }

    fn save_home_layout_preferences(
        &self,
        account_id: &str,
        prefs: &HomeLayoutPreferences,
    ) -> Result<(), ButterfinError> {
        let layout_json = serde_json::to_string(prefs).map_err(|e| ButterfinError::Storage {
            reason: format!("serialize home layout preferences: {e}"),
        })?;
        let updated_at = unix_timestamp_seconds();

        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let account: Option<(String, String)> = tx
            .query_row(
                "SELECT server_id, user_id FROM accounts WHERE account_id = ?1",
                params![account_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()
            .map_err(storage_err)?;
        let Some((server_id, user_id)) = account else {
            return Err(ButterfinError::InvalidInput {
                reason: format!("unknown account: {account_id}"),
            });
        };
        tx.execute(
            "INSERT INTO home_layout_preferences (account_id, layout_json, updated_at)
             VALUES (?1, ?2, ?3)
             ON CONFLICT(account_id) DO UPDATE SET
                layout_json = excluded.layout_json,
                updated_at = excluded.updated_at",
            params![account_id, layout_json, updated_at],
        )
        .map_err(storage_err)?;
        delete_home_cache_for_user(&tx, &server_id, &user_id)?;
        tx.commit().map_err(storage_err)
    }

    fn clear_home_layout_preferences(&self, account_id: &str) -> Result<(), ButterfinError> {
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let account: Option<(String, String)> = tx
            .query_row(
                "SELECT server_id, user_id FROM accounts WHERE account_id = ?1",
                params![account_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()
            .map_err(storage_err)?;
        tx.execute(
            "DELETE FROM home_layout_preferences WHERE account_id = ?1",
            params![account_id],
        )
        .map_err(storage_err)?;
        if let Some((server_id, user_id)) = account {
            delete_home_cache_for_user(&tx, &server_id, &user_id)?;
        }
        tx.commit().map_err(storage_err)
    }

    fn download_summaries_for_account(
        &self,
        account_id: &str,
    ) -> Result<Vec<DownloadSummaryRow>, ButterfinError> {
        let raw_rows: Vec<(DownloadSummaryRow, Option<String>)> = {
            let state = self.lock()?;
            let sql = format!(
                "SELECT {DOWNLOAD_SUMMARY_COLUMNS} FROM downloads
                 WHERE account_id = ?1
                 ORDER BY queue_position ASC, created_at_ms ASC, download_id ASC"
            );
            let mut stmt = state.conn.prepare_cached(&sql).map_err(storage_err)?;
            stmt.query_map(params![account_id], read_download_summary_row)
                .map_err(storage_err)?
                .collect::<Result<Vec<_>, _>>()
                .map_err(storage_err)?
        };
        Ok(raw_rows
            .into_iter()
            .map(|(mut summary, subtitle_json)| {
                summary.subtitle =
                    subtitle_json.and_then(|raw| serde_json::from_str::<ItemSubtitle>(&raw).ok());
                summary
            })
            .collect())
    }

    fn downloads_for_account(
        &self,
        account_id: &str,
    ) -> Result<Vec<StoredDownload>, ButterfinError> {
        self.query_downloads(
            "WHERE account_id = ?1 ORDER BY queue_position ASC, created_at_ms ASC, download_id ASC",
            params![account_id],
        )
    }

    fn downloads_for_series(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<Vec<StoredDownload>, ButterfinError> {
        self.query_downloads(
            "WHERE account_id = ?1 AND series_id = ?2
             ORDER BY season_number IS NULL, season_number ASC,
                      episode_number IS NULL, episode_number ASC, item_id ASC",
            params![account_id, series_id],
        )
    }

    fn completed_reconcile_rows(&self) -> Result<Vec<ReconcileDownloadRow>, ButterfinError> {
        let state = self.lock()?;
        let mut stmt = state
            .conn
            .prepare_cached(
                "SELECT download_id, media_rel_path, has_poster FROM downloads WHERE status = ?1",
            )
            .map_err(storage_err)?;
        stmt.query_map(params![DownloadStatus::Completed.as_key()], |row| {
            Ok(ReconcileDownloadRow {
                download_id: row.get(0)?,
                media_rel_path: row.get(1)?,
                has_poster: row.get::<_, i64>(2)? != 0,
            })
        })
        .map_err(storage_err)?
        .collect::<Result<Vec<_>, _>>()
        .map_err(storage_err)
    }

    fn download_by_id(&self, download_id: &str) -> Result<Option<StoredDownload>, ButterfinError> {
        self.query_download("WHERE download_id = ?1", params![download_id])
    }

    fn download_for_item(
        &self,
        account_id: &str,
        item_id: &str,
    ) -> Result<Option<StoredDownload>, ButterfinError> {
        self.query_download(
            "WHERE account_id = ?1 AND item_id = ?2",
            params![account_id, item_id],
        )
    }

    fn next_queued_download_id(&self, account_id: &str) -> Result<Option<String>, ButterfinError> {
        let state = self.lock()?;
        let mut stmt = state
            .conn
            .prepare_cached(
                "SELECT download_id FROM downloads
                 WHERE account_id = ?1 AND status = ?2
                 ORDER BY queue_position ASC, created_at_ms ASC
                 LIMIT 1",
            )
            .map_err(storage_err)?;
        stmt.query_row(
            params![account_id, DownloadStatus::Queued.as_key()],
            |row| row.get(0),
        )
        .optional()
        .map_err(storage_err)
    }

    fn all_download_ids(&self) -> Result<Vec<String>, ButterfinError> {
        query_strings(&self.lock()?.conn, "SELECT download_id FROM downloads", [])
    }

    fn download_ids_for_account(&self, account_id: &str) -> Result<Vec<String>, ButterfinError> {
        query_strings(
            &self.lock()?.conn,
            "SELECT download_id FROM downloads WHERE account_id = ?1",
            params![account_id],
        )
    }

    fn download_ids_for_server(&self, server_id: &str) -> Result<Vec<String>, ButterfinError> {
        query_strings(
            &self.lock()?.conn,
            "SELECT d.download_id FROM downloads d
             JOIN accounts a ON a.account_id = d.account_id
             WHERE a.server_id = ?1",
            params![server_id],
        )
    }

    fn upsert_downloads(
        &self,
        downloads: &[StoredDownload],
    ) -> Result<Vec<String>, ButterfinError> {
        if downloads.is_empty() {
            return Ok(Vec::new());
        }
        let encoded: Vec<(Option<String>, String)> = downloads
            .iter()
            .map(|download| {
                let subtitle_json =
                    serialize_optional_subtitle(download.snapshot.subtitle.as_ref())?;
                let metadata_json = serde_json::to_string(&download.snapshot).map_err(|e| {
                    ButterfinError::Storage {
                        reason: format!("serialize download snapshot: {e}"),
                    }
                })?;
                Ok((subtitle_json, metadata_json))
            })
            .collect::<Result<Vec<_>, ButterfinError>>()?;

        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let mut max_pos_by_account: HashMap<&str, i64> = HashMap::new();
        let mut replaced_ids = Vec::new();
        {
            let mut existing_stmt = tx
                .prepare_cached(
                    "SELECT download_id FROM downloads WHERE account_id = ?1 AND item_id = ?2",
                )
                .map_err(storage_err)?;
            let mut max_pos_stmt = tx
                .prepare_cached(
                    "SELECT COALESCE(MAX(queue_position), 0) FROM downloads WHERE account_id = ?1",
                )
                .map_err(storage_err)?;
            let mut upsert_stmt = tx
                .prepare_cached(
                    "INSERT INTO downloads (
                        download_id, account_id, item_id, media_source_id, media_kind,
                        series_id, series_name, season_id, season_number, episode_number,
                        title, subtitle_json, quality_preset, audio_stream_index,
                        burn_in_subtitle_index, status, failure_reason, queue_position,
                        bytes_downloaded, estimated_total_bytes, etag, media_rel_path,
                        has_poster, metadata_json, resume_position_ms, is_played,
                        created_at_ms, updated_at_ms
                     ) VALUES (
                        ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14,
                        ?15, ?16, ?17, ?18, ?19, ?20, ?21, ?22, ?23, ?24, ?25, ?26, ?27, ?28
                     )
                     ON CONFLICT(account_id, item_id) DO UPDATE SET
                        download_id = excluded.download_id,
                        media_source_id = excluded.media_source_id,
                        media_kind = excluded.media_kind,
                        series_id = excluded.series_id,
                        series_name = excluded.series_name,
                        season_id = excluded.season_id,
                        season_number = excluded.season_number,
                        episode_number = excluded.episode_number,
                        title = excluded.title,
                        subtitle_json = excluded.subtitle_json,
                        quality_preset = excluded.quality_preset,
                        audio_stream_index = excluded.audio_stream_index,
                        burn_in_subtitle_index = excluded.burn_in_subtitle_index,
                        status = excluded.status,
                        failure_reason = excluded.failure_reason,
                        queue_position = excluded.queue_position,
                        bytes_downloaded = excluded.bytes_downloaded,
                        estimated_total_bytes = excluded.estimated_total_bytes,
                        etag = excluded.etag,
                        media_rel_path = excluded.media_rel_path,
                        has_poster = excluded.has_poster,
                        metadata_json = excluded.metadata_json,
                        resume_position_ms = excluded.resume_position_ms,
                        is_played = excluded.is_played,
                        updated_at_ms = excluded.updated_at_ms",
                )
                .map_err(storage_err)?;

            for (download, (subtitle_json, metadata_json)) in downloads.iter().zip(encoded.iter()) {
                if let Some(existing_id) = existing_stmt
                    .query_row(params![download.account_id, download.item_id], |row| {
                        row.get::<_, String>(0)
                    })
                    .optional()
                    .map_err(storage_err)?
                    && existing_id != download.download_id
                {
                    replaced_ids.push(existing_id);
                }

                let current_max = match max_pos_by_account.get(download.account_id.as_str()) {
                    Some(&pos) => pos,
                    None => max_pos_stmt
                        .query_row(params![download.account_id], |row| row.get::<_, i64>(0))
                        .map_err(storage_err)?,
                };
                let next_pos = current_max.saturating_add(1);
                max_pos_by_account.insert(download.account_id.as_str(), next_pos);

                let failure_reason = (download.status == DownloadStatus::Failed)
                    .then_some(download.failure_reason)
                    .flatten()
                    .map(DownloadFailureReason::as_key);

                upsert_stmt
                    .execute(params![
                        download.download_id,
                        download.account_id,
                        download.item_id,
                        download.media_source_id,
                        download.media_kind.as_key(),
                        download.series_id,
                        download.series_name,
                        download.season_id,
                        download.season_number.map(i64::from),
                        download.episode_number.map(i64::from),
                        download.title,
                        subtitle_json,
                        download.quality.as_key(),
                        download.audio_stream_index.map(i64::from),
                        download.burn_in_subtitle_index.map(i64::from),
                        download.status.as_key(),
                        failure_reason,
                        next_pos,
                        to_sqlite_i64(download.bytes_downloaded),
                        download.estimated_total_bytes.map(to_sqlite_i64),
                        download.etag,
                        download.media_rel_path,
                        i64::from(download.has_poster),
                        metadata_json,
                        to_sqlite_i64(download.resume_position_ms),
                        i64::from(download.is_played),
                        download.created_at_ms,
                        download.updated_at_ms,
                    ])
                    .map_err(storage_err)?;
            }
        }
        tx.commit().map_err(storage_err)?;
        Ok(replaced_ids)
    }

    fn update_download_status(
        &self,
        download_id: &str,
        expected_status: DownloadStatus,
        status: DownloadStatus,
        failure_reason: Option<DownloadFailureReason>,
    ) -> Result<bool, ButterfinError> {
        let reason = (status == DownloadStatus::Failed)
            .then_some(failure_reason)
            .flatten();
        let sql = if reason == Some(DownloadFailureReason::MissingFiles) {
            "UPDATE downloads
             SET status = ?1, failure_reason = ?2, bytes_downloaded = 0,
                 etag = NULL, media_rel_path = NULL, has_poster = 0, updated_at_ms = ?3
             WHERE download_id = ?4 AND status = ?5"
        } else {
            "UPDATE downloads
             SET status = ?1, failure_reason = ?2, updated_at_ms = ?3
             WHERE download_id = ?4 AND status = ?5"
        };
        let state = self.lock()?;
        let updated = state
            .conn
            .execute(
                sql,
                params![
                    status.as_key(),
                    reason.map(DownloadFailureReason::as_key),
                    unix_timestamp_millis(),
                    download_id,
                    expected_status.as_key(),
                ],
            )
            .map_err(storage_err)?;
        Ok(updated > 0)
    }

    fn set_account_downloads_paused(
        &self,
        account_id: &str,
        paused: bool,
    ) -> Result<u32, ButterfinError> {
        let (target, from_a, from_b) = if paused {
            (
                DownloadStatus::Paused.as_key(),
                DownloadStatus::Queued.as_key(),
                DownloadStatus::Downloading.as_key(),
            )
        } else {
            (
                DownloadStatus::Queued.as_key(),
                DownloadStatus::Paused.as_key(),
                DownloadStatus::Failed.as_key(),
            )
        };
        let state = self.lock()?;
        let updated = state
            .conn
            .execute(
                "UPDATE downloads
                 SET status = ?1, failure_reason = NULL, updated_at_ms = ?2
                 WHERE account_id = ?3 AND status IN (?4, ?5)",
                params![target, unix_timestamp_millis(), account_id, from_a, from_b],
            )
            .map_err(storage_err)?;
        Ok(u32::try_from(updated).unwrap_or(u32::MAX))
    }

    fn update_download_transfer_progress(
        &self,
        download_id: &str,
        progress: &DownloadTransferProgress,
    ) -> Result<bool, ButterfinError> {
        let state = self.lock()?;
        let updated = state
            .conn
            .execute(
                "UPDATE downloads
                 SET bytes_downloaded = ?1, estimated_total_bytes = ?2,
                     etag = ?3, updated_at_ms = ?4
                 WHERE download_id = ?5 AND status IN (?6, ?7)",
                params![
                    to_sqlite_i64(progress.bytes_downloaded),
                    progress.estimated_total_bytes.map(to_sqlite_i64),
                    progress.etag,
                    unix_timestamp_millis(),
                    download_id,
                    DownloadStatus::Downloading.as_key(),
                    DownloadStatus::Paused.as_key(),
                ],
            )
            .map_err(storage_err)?;
        Ok(updated > 0)
    }

    fn mark_download_completed(
        &self,
        download_id: &str,
        media_source_id: &str,
        bytes_downloaded: u64,
        media_rel_path: &str,
        has_poster: bool,
        snapshot: &OfflineItemSnapshot,
    ) -> Result<bool, ButterfinError> {
        let subtitle_json = serialize_optional_subtitle(snapshot.subtitle.as_ref())?;
        let metadata_json =
            serde_json::to_string(snapshot).map_err(|e| ButterfinError::Storage {
                reason: format!("serialize download snapshot: {e}"),
            })?;
        let state = self.lock()?;
        let updated = state
            .conn
            .execute(
                "UPDATE downloads
                 SET status = ?1, failure_reason = NULL, etag = NULL,
                     media_source_id = ?2, bytes_downloaded = ?3, estimated_total_bytes = ?3,
                     media_rel_path = ?4, has_poster = ?5, subtitle_json = ?6,
                     metadata_json = ?7, updated_at_ms = ?8
                 WHERE download_id = ?9 AND status = ?10",
                params![
                    DownloadStatus::Completed.as_key(),
                    media_source_id,
                    to_sqlite_i64(bytes_downloaded),
                    media_rel_path,
                    i64::from(has_poster),
                    subtitle_json,
                    metadata_json,
                    unix_timestamp_millis(),
                    download_id,
                    DownloadStatus::Downloading.as_key(),
                ],
            )
            .map_err(storage_err)?;
        Ok(updated > 0)
    }

    fn clear_download_poster(&self, download_id: &str) -> Result<(), ButterfinError> {
        let state = self.lock()?;
        state
            .conn
            .execute(
                "UPDATE downloads SET has_poster = 0, updated_at_ms = ?1
                 WHERE download_id = ?2 AND status = ?3 AND has_poster != 0",
                params![
                    unix_timestamp_millis(),
                    download_id,
                    DownloadStatus::Completed.as_key(),
                ],
            )
            .map_err(storage_err)?;
        Ok(())
    }

    fn update_download_playback_state(
        &self,
        account_id: &str,
        item_id: &str,
        resume_position_ms: u64,
        is_played: bool,
        clear_pending_report: bool,
    ) -> Result<(), ButterfinError> {
        let now_ms = unix_timestamp_millis();
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        tx.execute(
            "UPDATE downloads
             SET resume_position_ms = ?3, is_played = ?4, updated_at_ms = ?5
             WHERE account_id = ?1 AND item_id = ?2",
            params![
                account_id,
                item_id,
                to_sqlite_i64(resume_position_ms),
                i64::from(is_played),
                now_ms,
            ],
        )
        .map_err(storage_err)?;
        if clear_pending_report {
            tx.execute(
                "DELETE FROM pending_playback_reports WHERE account_id = ?1 AND item_id = ?2",
                params![account_id, item_id],
            )
            .map_err(storage_err)?;
        }
        tx.commit().map_err(storage_err)
    }

    fn record_offline_playback(
        &self,
        report: &PendingPlaybackReport,
    ) -> Result<(), ButterfinError> {
        let now_ms = unix_timestamp_millis();
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        tx.execute(
            "UPDATE downloads
             SET resume_position_ms = ?3, is_played = MAX(is_played, ?4), updated_at_ms = ?5
             WHERE account_id = ?1 AND item_id = ?2",
            params![
                report.account_id,
                report.item_id,
                to_sqlite_i64(report.position_ms),
                i64::from(report.is_played),
                now_ms,
            ],
        )
        .map_err(storage_err)?;
        tx.execute(
            "INSERT INTO pending_playback_reports
                (account_id, item_id, position_ms, is_played, recorded_at_ms, revision)
             VALUES (?1, ?2, ?3, ?4, ?5, 1)
             ON CONFLICT(account_id, item_id) DO UPDATE SET
                position_ms = excluded.position_ms,
                is_played = excluded.is_played,
                recorded_at_ms = excluded.recorded_at_ms,
                revision = pending_playback_reports.revision + 1",
            params![
                report.account_id,
                report.item_id,
                to_sqlite_i64(report.position_ms),
                i64::from(report.is_played),
                report.recorded_at_ms,
            ],
        )
        .map_err(storage_err)?;
        tx.commit().map_err(storage_err)
    }

    fn apply_server_playback_state_if_unchanged(
        &self,
        account_id: &str,
        item_id: &str,
        expected_revision: i64,
        resume_position_ms: u64,
        is_played: bool,
    ) -> Result<bool, ButterfinError> {
        let now_ms = unix_timestamp_millis();
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let deleted = tx
            .execute(
                "DELETE FROM pending_playback_reports
                 WHERE account_id = ?1 AND item_id = ?2 AND revision = ?3",
                params![account_id, item_id, expected_revision],
            )
            .map_err(storage_err)?;
        if deleted == 0 {
            tx.commit().map_err(storage_err)?;
            return Ok(false);
        }
        tx.execute(
            "UPDATE downloads
             SET resume_position_ms = ?3, is_played = ?4, updated_at_ms = ?5
             WHERE account_id = ?1 AND item_id = ?2",
            params![
                account_id,
                item_id,
                to_sqlite_i64(resume_position_ms),
                i64::from(is_played),
                now_ms,
            ],
        )
        .map_err(storage_err)?;
        tx.commit().map_err(storage_err)?;
        Ok(true)
    }

    fn reset_stale_downloading_to_queued(
        &self,
        exclude_download_ids: &[String],
    ) -> Result<u32, ButterfinError> {
        let now_ms = unix_timestamp_millis();
        let excluded: HashSet<&str> = exclude_download_ids.iter().map(String::as_str).collect();
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let stale_ids = query_strings(
            &tx,
            "SELECT download_id FROM downloads WHERE status = ?1",
            params![DownloadStatus::Downloading.as_key()],
        )?;
        let mut updated = 0_u32;
        for id in stale_ids
            .into_iter()
            .filter(|id| !excluded.contains(id.as_str()))
        {
            let n = tx
                .execute(
                    "UPDATE downloads SET status = ?1, failure_reason = NULL, updated_at_ms = ?2
                     WHERE download_id = ?3 AND status = ?4",
                    params![
                        DownloadStatus::Queued.as_key(),
                        now_ms,
                        id,
                        DownloadStatus::Downloading.as_key(),
                    ],
                )
                .map_err(storage_err)?;
            updated = updated.saturating_add(u32::try_from(n).unwrap_or(u32::MAX));
        }
        tx.commit().map_err(storage_err)?;
        Ok(updated)
    }

    fn reorder_downloads(
        &self,
        account_id: &str,
        ordered_download_ids: &[String],
    ) -> Result<(), ButterfinError> {
        if ordered_download_ids.is_empty() {
            return Ok(());
        }
        let now_ms = unix_timestamp_millis();
        let mut state = self.lock()?;
        let tx = state
            .conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_err)?;
        let rows = query_strings(
            &tx,
            "SELECT download_id FROM downloads
             WHERE account_id = ?1 AND status != ?2
             ORDER BY queue_position ASC, created_at_ms ASC",
            params![account_id, DownloadStatus::Completed.as_key()],
        )?;
        let valid_ids: HashSet<&str> = rows.iter().map(String::as_str).collect();
        let mut assigned: HashSet<&str> = HashSet::with_capacity(rows.len());
        let mut final_order: Vec<&str> = Vec::with_capacity(rows.len());
        for id in ordered_download_ids.iter().map(String::as_str) {
            if valid_ids.contains(id) && assigned.insert(id) {
                final_order.push(id);
            }
        }
        for id in rows.iter().map(String::as_str) {
            if assigned.insert(id) {
                final_order.push(id);
            }
        }
        {
            let mut update_stmt = tx
                .prepare_cached(
                    "UPDATE downloads SET queue_position = ?1, updated_at_ms = ?2
                     WHERE account_id = ?3 AND download_id = ?4",
                )
                .map_err(storage_err)?;
            for (idx, download_id) in final_order.into_iter().enumerate() {
                let pos = i64::try_from(idx + 1).unwrap_or(i64::MAX);
                update_stmt
                    .execute(params![pos, now_ms, account_id, download_id])
                    .map_err(storage_err)?;
            }
        }
        tx.commit().map_err(storage_err)
    }

    fn delete_downloads(
        &self,
        query: DownloadDeleteQuery<'_>,
    ) -> Result<Vec<String>, ButterfinError> {
        let state = self.lock()?;
        match query {
            DownloadDeleteQuery::Item(download_id) => query_strings(
                &state.conn,
                "DELETE FROM downloads WHERE download_id = ?1 RETURNING download_id",
                params![download_id],
            ),
            DownloadDeleteQuery::Series {
                account_id,
                series_id,
                completed_only: true,
            } => query_strings(
                &state.conn,
                "DELETE FROM downloads
                 WHERE account_id = ?1 AND series_id = ?2 AND status = ?3
                 RETURNING download_id",
                params![account_id, series_id, DownloadStatus::Completed.as_key()],
            ),
            DownloadDeleteQuery::Series {
                account_id,
                series_id,
                completed_only: false,
            } => query_strings(
                &state.conn,
                "DELETE FROM downloads
                 WHERE account_id = ?1 AND series_id = ?2
                 RETURNING download_id",
                params![account_id, series_id],
            ),
            DownloadDeleteQuery::Account(account_id) => query_strings(
                &state.conn,
                "DELETE FROM downloads WHERE account_id = ?1 RETURNING download_id",
                params![account_id],
            ),
        }
    }

    fn pending_playback_reports(&self) -> Result<Vec<PendingPlaybackReport>, ButterfinError> {
        let state = self.lock()?;
        let mut stmt = state
            .conn
            .prepare_cached(
                "SELECT account_id, item_id, position_ms, is_played, recorded_at_ms, revision
                 FROM pending_playback_reports
                 ORDER BY recorded_at_ms ASC, account_id ASC, item_id ASC",
            )
            .map_err(storage_err)?;
        stmt.query_map([], |row| {
            Ok(PendingPlaybackReport {
                account_id: row.get(0)?,
                item_id: row.get(1)?,
                position_ms: from_sqlite_u64(row.get(2)?),
                is_played: row.get::<_, i64>(3)? != 0,
                recorded_at_ms: row.get(4)?,
                revision: row.get(5)?,
            })
        })
        .map_err(storage_err)?
        .collect::<Result<Vec<_>, _>>()
        .map_err(storage_err)
    }

    fn delete_pending_playback_report(
        &self,
        account_id: &str,
        item_id: &str,
        expected_revision: Option<i64>,
    ) -> Result<(), ButterfinError> {
        let state = self.lock()?;
        match expected_revision {
            Some(revision) => state.conn.execute(
                "DELETE FROM pending_playback_reports
                 WHERE account_id = ?1 AND item_id = ?2 AND revision = ?3",
                params![account_id, item_id, revision],
            ),
            None => state.conn.execute(
                "DELETE FROM pending_playback_reports WHERE account_id = ?1 AND item_id = ?2",
                params![account_id, item_id],
            ),
        }
        .map_err(storage_err)?;
        Ok(())
    }
}

impl SqliteStore {
    fn query_downloads<P: rusqlite::Params>(
        &self,
        tail_sql: &str,
        params: P,
    ) -> Result<Vec<StoredDownload>, ButterfinError> {
        let raw_rows = {
            let state = self.lock()?;
            let sql = format!("SELECT {DOWNLOAD_SELECT_COLUMNS} FROM downloads {tail_sql}");
            let mut stmt = state.conn.prepare_cached(&sql).map_err(storage_err)?;
            stmt.query_map(params, read_download_row)
                .map_err(storage_err)?
                .collect::<Result<Vec<_>, _>>()
                .map_err(storage_err)?
        };
        raw_rows.into_iter().map(finish_stored_download).collect()
    }

    fn query_download<P: rusqlite::Params>(
        &self,
        tail_sql: &str,
        params: P,
    ) -> Result<Option<StoredDownload>, ButterfinError> {
        let raw = {
            let state = self.lock()?;
            let sql = format!("SELECT {DOWNLOAD_SELECT_COLUMNS} FROM downloads {tail_sql}");
            let mut stmt = state.conn.prepare_cached(&sql).map_err(storage_err)?;
            stmt.query_row(params, read_download_row)
                .optional()
                .map_err(storage_err)?
        };
        raw.map(finish_stored_download).transpose()
    }
}

fn query_strings<P: rusqlite::Params>(
    conn: &Connection,
    sql: &str,
    params: P,
) -> Result<Vec<String>, ButterfinError> {
    let mut stmt = conn.prepare_cached(sql).map_err(storage_err)?;
    stmt.query_map(params, |row| row.get(0))
        .map_err(storage_err)?
        .collect::<Result<Vec<_>, _>>()
        .map_err(storage_err)
}

fn serialize_optional_subtitle(
    subtitle: Option<&ItemSubtitle>,
) -> Result<Option<String>, ButterfinError> {
    subtitle
        .map(serde_json::to_string)
        .transpose()
        .map_err(|e| ButterfinError::Storage {
            reason: format!("serialize download subtitle: {e}"),
        })
}

fn parse_sql_column<T>(
    row: &rusqlite::Row<'_>,
    col: usize,
    parse: impl FnOnce(&str) -> Option<T>,
    label: &str,
) -> rusqlite::Result<T> {
    let raw: String = row.get(col)?;
    parse(&raw).ok_or_else(|| {
        rusqlite::Error::FromSqlConversionFailure(
            col,
            rusqlite::types::Type::Text,
            Box::new(std::io::Error::new(
                std::io::ErrorKind::InvalidData,
                format!("invalid {label}: {raw}"),
            )),
        )
    })
}

fn get_opt_u32(row: &rusqlite::Row<'_>, col: usize) -> rusqlite::Result<Option<u32>> {
    Ok(row
        .get::<_, Option<i64>>(col)?
        .and_then(|v| u32::try_from(v).ok()))
}

fn read_download_summary_row(
    row: &rusqlite::Row<'_>,
) -> rusqlite::Result<(DownloadSummaryRow, Option<String>)> {
    let media_kind = parse_sql_column(row, 2, MediaKind::from_key, "download media kind")?;
    let subtitle_json: Option<String> = row.get(4)?;
    let quality = parse_sql_column(row, 9, DownloadQuality::from_key, "download quality")?;
    let status = parse_sql_column(row, 10, DownloadStatus::from_key, "download status")?;
    let failure_reason: Option<String> = row.get(11)?;
    let summary = DownloadSummaryRow {
        download_id: row.get(0)?,
        item_id: row.get(1)?,
        media_kind,
        title: row.get(3)?,
        subtitle: None,
        series_id: row.get(5)?,
        series_name: row.get(6)?,
        season_number: get_opt_u32(row, 7)?,
        episode_number: get_opt_u32(row, 8)?,
        quality,
        status,
        failure_reason: failure_reason
            .as_deref()
            .and_then(DownloadFailureReason::from_key),
        bytes_downloaded: from_sqlite_u64(row.get(12)?),
        estimated_total_bytes: row.get::<_, Option<i64>>(13)?.map(from_sqlite_u64),
        has_poster: row.get::<_, i64>(14)? != 0,
        resume_position_ms: from_sqlite_u64(row.get(15)?),
    };
    Ok((summary, subtitle_json))
}

fn read_download_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<(StoredDownload, String)> {
    let media_kind = parse_sql_column(row, 4, MediaKind::from_key, "download media kind")?;
    let quality = parse_sql_column(row, 11, DownloadQuality::from_key, "download quality")?;
    let status = parse_sql_column(row, 14, DownloadStatus::from_key, "download status")?;
    let failure_reason: Option<String> = row.get(15)?;
    let metadata_json: String = row.get(21)?;
    let download = StoredDownload {
        download_id: row.get(0)?,
        account_id: row.get(1)?,
        item_id: row.get(2)?,
        media_source_id: row.get(3)?,
        media_kind,
        series_id: row.get(5)?,
        series_name: row.get(6)?,
        season_id: row.get(7)?,
        season_number: get_opt_u32(row, 8)?,
        episode_number: get_opt_u32(row, 9)?,
        title: row.get(10)?,
        quality,
        audio_stream_index: get_opt_u32(row, 12)?,
        burn_in_subtitle_index: get_opt_u32(row, 13)?,
        status,
        failure_reason: failure_reason
            .as_deref()
            .and_then(DownloadFailureReason::from_key),
        bytes_downloaded: from_sqlite_u64(row.get(16)?),
        estimated_total_bytes: row.get::<_, Option<i64>>(17)?.map(from_sqlite_u64),
        etag: row.get(18)?,
        media_rel_path: row.get(19)?,
        has_poster: row.get::<_, i64>(20)? != 0,
        snapshot: OfflineItemSnapshot::default(),
        resume_position_ms: from_sqlite_u64(row.get(22)?),
        is_played: row.get::<_, i64>(23)? != 0,
        created_at_ms: row.get(24)?,
        updated_at_ms: row.get(25)?,
    };
    Ok((download, metadata_json))
}

fn finish_stored_download(
    (mut download, metadata_json): (StoredDownload, String),
) -> Result<StoredDownload, ButterfinError> {
    download.snapshot =
        serde_json::from_str(&metadata_json).map_err(|e| ButterfinError::Storage {
            reason: format!("corrupt download metadata JSON: {e}"),
        })?;
    Ok(download)
}

fn to_sqlite_i64(value: u64) -> i64 {
    i64::try_from(value).unwrap_or(i64::MAX)
}

fn from_sqlite_u64(value: i64) -> u64 {
    u64::try_from(value).unwrap_or(0)
}

struct SavedServerRow {
    server_id: String,
    server_name: String,
    server_url: String,
    local_url: Option<String>,
    remote_url: Option<String>,
}

fn read_saved_server_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<SavedServerRow> {
    Ok(SavedServerRow {
        server_id: row.get(0)?,
        server_name: row.get(1)?,
        server_url: row.get(2)?,
        local_url: row.get(3)?,
        remote_url: row.get(4)?,
    })
}

fn load_saved_server_row(
    conn: &Connection,
    server_id: &str,
) -> Result<Option<SavedServerRow>, ButterfinError> {
    let mut stmt = conn
        .prepare_cached(
            "SELECT server_id, server_name, server_url, local_url, remote_url
             FROM servers
             WHERE server_id = ?1",
        )
        .map_err(storage_err)?;
    stmt.query_row(params![server_id], read_saved_server_row)
        .optional()
        .map_err(storage_err)
}

fn parse_optional_stored_url(raw: Option<&str>) -> Option<ServerUrl> {
    raw.and_then(|value| ServerUrl::parse(value).ok())
}

fn row_to_saved_server(row: SavedServerRow) -> Result<SavedServer, ButterfinError> {
    let active_url = parse_stored_server_url(&row.server_url)?;
    let local_url = parse_optional_stored_url(row.local_url.as_deref());
    let remote_url = parse_optional_stored_url(row.remote_url.as_deref());
    let active_endpoint_kind =
        resolve_endpoint_kind(&active_url, local_url.as_ref(), remote_url.as_ref());
    Ok(SavedServer {
        server_id: row.server_id,
        server_name: row.server_name,
        server_url: active_url.as_str().to_string(),
        local_url: local_url.map(|url| url.as_str().to_string()),
        remote_url: remote_url.map(|url| url.as_str().to_string()),
        active_endpoint_kind,
    })
}

struct HomeCacheRewriteSnapshot {
    old_bases: Vec<String>,
    rows: Vec<(String, String)>,
}

fn rewrite_avatars_and_snapshot_home_cache(
    conn: &Connection,
    server_id: &str,
    previous: &SavedServerRow,
    new_base: &str,
) -> Result<HomeCacheRewriteSnapshot, ButterfinError> {
    let mut old_bases: Vec<String> = Vec::with_capacity(3);
    old_bases.push(previous.server_url.clone());
    if let Some(ref local) = previous.local_url
        && !old_bases.contains(local)
    {
        old_bases.push(local.clone());
    }
    if let Some(ref remote) = previous.remote_url
        && !old_bases.contains(remote)
    {
        old_bases.push(remote.clone());
    }
    let old_base_refs: Vec<&str> = old_bases.iter().map(String::as_str).collect();

    let account_avatars: Vec<(String, String)> = {
        let mut stmt = conn
            .prepare_cached(
                "SELECT account_id, avatar_url
                 FROM accounts
                 WHERE server_id = ?1 AND avatar_url IS NOT NULL",
            )
            .map_err(storage_err)?;
        let rows = stmt
            .query_map(params![server_id], |row| Ok((row.get(0)?, row.get(1)?)))
            .map_err(storage_err)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(storage_err)?
    };
    for (account_id, avatar_url) in account_avatars {
        if let Some(rewritten) = rewrite_url_base(&avatar_url, &old_base_refs, new_base) {
            conn.execute(
                "UPDATE accounts SET avatar_url = ?1 WHERE account_id = ?2",
                params![rewritten, account_id],
            )
            .map_err(storage_err)?;
        }
    }

    let prefix_start = format!("{server_id}:");
    let prefix_end = format!("{server_id};");
    let rows: Vec<(String, String)> = {
        let mut stmt = conn
            .prepare_cached(
                "SELECT cache_key, payload_json
                 FROM home_cache
                 WHERE cache_key >= ?1 AND cache_key < ?2",
            )
            .map_err(storage_err)?;
        let mapped = stmt
            .query_map(params![prefix_start, prefix_end], |row| {
                Ok((row.get(0)?, row.get(1)?))
            })
            .map_err(storage_err)?;
        mapped.collect::<Result<Vec<_>, _>>().map_err(storage_err)?
    };

    Ok(HomeCacheRewriteSnapshot { old_bases, rows })
}

fn prepare_rewritten_home_cache_entries(
    snapshot: HomeCacheRewriteSnapshot,
    new_base: &str,
) -> Result<Vec<(String, String, String)>, ButterfinError> {
    let old_base_refs: Vec<&str> = snapshot.old_bases.iter().map(String::as_str).collect();
    let mut updates = Vec::new();
    for (cache_key, payload_json) in snapshot.rows {
        let Ok(mut feed) = serde_json::from_str::<HomeFeed>(&payload_json) else {
            continue;
        };
        let mut changed = false;
        for rail in &mut feed.rails {
            for card in &mut rail.items {
                if let Some(ref image_url) = card.image_url
                    && let Some(rewritten) = rewrite_url_base(image_url, &old_base_refs, new_base)
                {
                    card.image_url = Some(rewritten);
                    changed = true;
                }
                if let Some(ref backdrop_url) = card.backdrop_url
                    && let Some(rewritten) =
                        rewrite_url_base(backdrop_url, &old_base_refs, new_base)
                {
                    card.backdrop_url = Some(rewritten);
                    changed = true;
                }
            }
        }
        if changed {
            let updated_json =
                serde_json::to_string(&feed).map_err(|e| ButterfinError::Storage {
                    reason: format!("serialize rewritten home cache: {e}"),
                })?;
            updates.push((cache_key, payload_json, updated_json));
        }
    }
    Ok(updates)
}

struct AccountSessionRow {
    account_id: String,
    server_url: String,
    local_url: Option<String>,
    remote_url: Option<String>,
    server_name: String,
    server_id: String,
    user_id: String,
    username: String,
    avatar_url: Option<String>,
    access_token: String,
    pin_hash: Option<String>,
    pin_salt: Option<String>,
}

fn has_stored_pin(pin_hash: &Option<String>, pin_salt: &Option<String>) -> bool {
    pin_hash.as_deref().is_some_and(|value| !value.is_empty())
        && pin_salt.as_deref().is_some_and(|value| !value.is_empty())
}

fn read_account_session_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<AccountSessionRow> {
    Ok(AccountSessionRow {
        account_id: row.get(0)?,
        server_url: row.get(1)?,
        local_url: row.get(2)?,
        remote_url: row.get(3)?,
        server_name: row.get(4)?,
        server_id: row.get(5)?,
        user_id: row.get(6)?,
        username: row.get(7)?,
        avatar_url: row.get(8)?,
        access_token: row.get(9)?,
        pin_hash: row.get(10)?,
        pin_salt: row.get(11)?,
    })
}

fn row_to_active_session(row: AccountSessionRow, server_url: ServerUrl) -> ActiveSession {
    let local_url = parse_optional_stored_url(row.local_url.as_deref());
    let remote_url = parse_optional_stored_url(row.remote_url.as_deref());
    let active_endpoint_kind =
        resolve_endpoint_kind(&server_url, local_url.as_ref(), remote_url.as_ref());
    ActiveSession {
        account_id: row.account_id,
        server_url,
        local_url,
        remote_url,
        active_endpoint_kind,
        server_name: row.server_name,
        server_id: row.server_id,
        user_id: row.user_id,
        username: row.username,
        avatar_url: row.avatar_url,
        access_token: row.access_token,
        has_pin: has_stored_pin(&row.pin_hash, &row.pin_salt),
    }
}

fn parse_stored_server_url(raw: &str) -> Result<ServerUrl, ButterfinError> {
    ServerUrl::parse(raw).map_err(|e| ButterfinError::Storage {
        reason: format!("stored session URL is invalid: {e}"),
    })
}

fn load_active_session(conn: &Connection) -> Result<Option<ActiveSession>, ButterfinError> {
    let mut stmt = conn
        .prepare_cached(
            "SELECT
                a.account_id,
                s.server_url,
                s.local_url,
                s.remote_url,
                s.server_name,
                a.server_id,
                a.user_id,
                a.username,
                a.avatar_url,
                a.access_token,
                a.pin_hash,
                a.pin_salt
             FROM meta m
             INNER JOIN accounts a ON a.account_id = m.value
             INNER JOIN servers s ON s.server_id = a.server_id
             WHERE m.key = ?1",
        )
        .map_err(storage_err)?;
    let row = stmt
        .query_row(params![ACTIVE_ACCOUNT_ID_KEY], read_account_session_row)
        .optional()
        .map_err(storage_err)?;

    match row {
        None => Ok(None),
        Some(row) => {
            let server_url = parse_stored_server_url(&row.server_url)?;
            Ok(Some(row_to_active_session(row, server_url)))
        }
    }
}

fn load_account_session(
    conn: &Connection,
    account_id: &str,
) -> Result<Option<ActiveSession>, ButterfinError> {
    let mut stmt = conn
        .prepare_cached(
            "SELECT
                a.account_id,
                s.server_url,
                s.local_url,
                s.remote_url,
                s.server_name,
                a.server_id,
                a.user_id,
                a.username,
                a.avatar_url,
                a.access_token,
                a.pin_hash,
                a.pin_salt
             FROM accounts a
             INNER JOIN servers s ON s.server_id = a.server_id
             WHERE a.account_id = ?1",
        )
        .map_err(storage_err)?;
    let row = stmt
        .query_row(params![account_id], read_account_session_row)
        .optional()
        .map_err(storage_err)?;

    match row {
        None => Ok(None),
        Some(row) => {
            let server_url = parse_stored_server_url(&row.server_url)?;
            Ok(Some(row_to_active_session(row, server_url)))
        }
    }
}

fn load_server_sessions(
    conn: &Connection,
    server_id: &str,
) -> Result<Vec<ActiveSession>, ButterfinError> {
    let mut stmt = conn
        .prepare_cached(
            "SELECT
                a.account_id,
                s.server_url,
                s.local_url,
                s.remote_url,
                s.server_name,
                a.server_id,
                a.user_id,
                a.username,
                a.avatar_url,
                a.access_token,
                a.pin_hash,
                a.pin_salt
             FROM accounts a
             INNER JOIN servers s ON s.server_id = a.server_id
             WHERE a.server_id = ?1
             ORDER BY a.last_used_at DESC, a.username ASC, a.account_id ASC",
        )
        .map_err(storage_err)?;
    let rows = stmt
        .query_map(params![server_id], read_account_session_row)
        .map_err(storage_err)?
        .collect::<Result<Vec<_>, _>>()
        .map_err(storage_err)?;

    let Some(first) = rows.first() else {
        return Ok(Vec::new());
    };
    let server_url = parse_stored_server_url(&first.server_url)?;
    Ok(rows
        .into_iter()
        .map(|row| row_to_active_session(row, server_url.clone()))
        .collect())
}

fn load_settings(conn: &Connection) -> Result<AppSettings, ButterfinError> {
    let mut stmt = conn
        .prepare_cached("SELECT key, value FROM meta")
        .map_err(storage_err)?;
    let rows = stmt
        .query_map([], |row| {
            Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?))
        })
        .map_err(storage_err)?;
    let mut meta = HashMap::new();
    for row in rows {
        let (key, value) = row.map_err(storage_err)?;
        meta.insert(key, value);
    }

    let meta_str = |key: &str| meta.get(key).map(String::as_str);

    let accent = meta_str(ACCENT_PALETTE_KEY)
        .and_then(AccentPalette::from_key)
        .unwrap_or_default();
    let max_bitrate_bps = meta_str(MAX_BITRATE_BPS_KEY)
        .and_then(|raw| raw.trim().parse::<u32>().ok())
        .filter(|&bps| bps > 0);
    let seek_back_seconds =
        parse_seek_interval(meta_str(SEEK_BACK_SECONDS_KEY), DEFAULT_SEEK_BACK_SECONDS);
    let seek_forward_seconds = parse_seek_interval(
        meta_str(SEEK_FORWARD_SECONDS_KEY),
        DEFAULT_SEEK_FORWARD_SECONDS,
    );
    let subtitle_style = SubtitleStyle {
        size: meta_str(SUBTITLE_SIZE_KEY)
            .and_then(SubtitleSize::from_key)
            .unwrap_or_default(),
        color: meta_str(SUBTITLE_COLOR_KEY)
            .and_then(SubtitleColor::from_key)
            .unwrap_or_default(),
        background: meta_str(SUBTITLE_BACKGROUND_KEY)
            .and_then(SubtitleBackground::from_key)
            .unwrap_or_default(),
        edge: meta_str(SUBTITLE_EDGE_KEY)
            .and_then(SubtitleEdge::from_key)
            .unwrap_or_default(),
        position: meta_str(SUBTITLE_POSITION_KEY)
            .and_then(SubtitlePosition::from_key)
            .unwrap_or_default(),
    };
    let segment_skip_preferences = SegmentSkipPreferences {
        intro: parse_segment_skip_mode(meta_str(SEGMENT_SKIP_INTRO_KEY)),
        recap: parse_segment_skip_mode(meta_str(SEGMENT_SKIP_RECAP_KEY)),
        outro: parse_segment_skip_mode(meta_str(SEGMENT_SKIP_OUTRO_KEY)),
        preview: parse_segment_skip_mode(meta_str(SEGMENT_SKIP_PREVIEW_KEY)),
        commercial: parse_segment_skip_mode(meta_str(SEGMENT_SKIP_COMMERCIAL_KEY)),
    };
    let auto_play_next_episode = parse_bool_meta(meta_str(AUTO_PLAY_NEXT_EPISODE_KEY), true);
    let idle_timeout_minutes = parse_idle_timeout(meta_str(IDLE_TIMEOUT_MINUTES_KEY));
    let startup_behavior = meta_str(STARTUP_BEHAVIOR_KEY)
        .and_then(StartupBehavior::from_key)
        .unwrap_or_default();
    let match_frame_rate_mode = meta_str(MATCH_FRAME_RATE_MODE_KEY)
        .and_then(MatchFrameRateMode::from_key)
        .unwrap_or_default();
    let audio_offset_ms = parse_audio_offset(meta_str(AUDIO_OFFSET_MS_KEY));
    let audio_normalization_mode = meta_str(AUDIO_NORMALIZATION_MODE_KEY)
        .and_then(AudioNormalizationMode::from_key)
        .unwrap_or_default();
    let time_format = meta_str(TIME_FORMAT_KEY)
        .and_then(TimeFormatPreference::from_key)
        .unwrap_or_default();
    let date_format = meta_str(DATE_FORMAT_KEY)
        .and_then(DateFormatPreference::from_key)
        .unwrap_or_default();
    let download_quality = meta_str(DOWNLOAD_QUALITY_KEY)
        .and_then(DownloadQuality::from_key)
        .unwrap_or_default();
    let download_wifi_only = parse_bool_meta(meta_str(DOWNLOAD_WIFI_ONLY_KEY), true);
    let delete_download_after_watching =
        parse_bool_meta(meta_str(DELETE_DOWNLOAD_AFTER_WATCHING_KEY), false);

    Ok(AppSettings {
        accent,
        max_bitrate_bps,
        seek_back_seconds,
        seek_forward_seconds,
        subtitle_style,
        segment_skip_preferences,
        auto_play_next_episode,
        idle_timeout_minutes,
        startup_behavior,
        match_frame_rate_mode,
        audio_offset_ms,
        audio_normalization_mode,
        time_format,
        date_format,
        download_quality,
        download_wifi_only,
        delete_download_after_watching,
    })
}

fn unix_timestamp_seconds() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs() as i64
}

fn next_last_used_at(conn: &Connection) -> Result<i64, ButterfinError> {
    let now = unix_timestamp_seconds();
    let max_existing: i64 = conn
        .query_row(
            "SELECT MAX(ts) FROM (
                SELECT COALESCE(MAX(last_used_at), 0) AS ts FROM servers
                UNION ALL
                SELECT COALESCE(MAX(last_used_at), 0) AS ts FROM accounts
            )",
            [],
            |row| row.get(0),
        )
        .map_err(storage_err)?;
    Ok(now.max(max_existing.saturating_add(1)))
}

fn next_home_cache_updated_at(conn: &Connection) -> Result<i64, ButterfinError> {
    let now = unix_timestamp_seconds();
    let max_existing: i64 = conn
        .query_row(
            "SELECT COALESCE(MAX(updated_at), 0) FROM home_cache",
            [],
            |row| row.get(0),
        )
        .map_err(storage_err)?;
    Ok(now.max(max_existing.saturating_add(1)))
}

fn upsert_home_cache_entry(
    conn: &Connection,
    cache_key: &str,
    payload_json: &str,
) -> Result<(), ButterfinError> {
    let updated_at = next_home_cache_updated_at(conn)?;
    conn.execute(
        "INSERT INTO home_cache (cache_key, payload_json, updated_at)
         VALUES (?1, ?2, ?3)
         ON CONFLICT(cache_key) DO UPDATE SET
            payload_json = excluded.payload_json,
            updated_at = excluded.updated_at",
        params![cache_key, payload_json, updated_at],
    )
    .map_err(storage_err)?;
    conn.execute(
        "DELETE FROM home_cache
         WHERE cache_key NOT IN (
            SELECT cache_key
            FROM home_cache
            ORDER BY updated_at DESC, cache_key DESC
            LIMIT ?1
         )",
        params![MAX_HOME_CACHE_ENTRIES],
    )
    .map_err(storage_err)?;
    Ok(())
}

fn home_cache_prefix_range(server_id: &str, user_id: &str) -> (String, String) {
    (
        format!("{server_id}:{user_id}:"),
        format!("{server_id}:{user_id};"),
    )
}

fn delete_home_cache_for_user(
    conn: &Connection,
    server_id: &str,
    user_id: &str,
) -> Result<(), ButterfinError> {
    let (prefix_start, prefix_end) = home_cache_prefix_range(server_id, user_id);
    conn.execute(
        "DELETE FROM home_cache WHERE cache_key >= ?1 AND cache_key < ?2",
        params![prefix_start, prefix_end],
    )
    .map_err(storage_err)?;
    Ok(())
}

fn upsert_meta(conn: &Connection, key: &str, value: &str) -> Result<(), ButterfinError> {
    conn.execute(
        "INSERT INTO meta (key, value) VALUES (?1, ?2)
         ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        params![key, value],
    )
    .map_err(storage_err)?;
    Ok(())
}

fn parse_seek_interval(raw: Option<&str>, default: u32) -> u32 {
    raw.and_then(|value| value.trim().parse::<u32>().ok())
        .filter(|&seconds| is_valid_seek_interval(seconds))
        .unwrap_or(default)
}

fn parse_segment_skip_mode(raw: Option<&str>) -> SegmentSkipMode {
    raw.and_then(SegmentSkipMode::from_key).unwrap_or_default()
}

fn parse_bool_meta(raw: Option<&str>, default: bool) -> bool {
    raw.and_then(|value| match value.trim().to_ascii_lowercase().as_str() {
        "true" => Some(true),
        "false" => Some(false),
        _ => None,
    })
    .unwrap_or(default)
}

fn parse_idle_timeout(raw: Option<&str>) -> Option<u32> {
    let Some(raw) = raw else {
        return Some(DEFAULT_IDLE_TIMEOUT_MINUTES);
    };
    let trimmed = raw.trim();
    if trimmed.eq_ignore_ascii_case(IDLE_TIMEOUT_OFF_VALUE) {
        return None;
    }
    Some(
        trimmed
            .parse::<u32>()
            .ok()
            .filter(|&minutes| is_valid_idle_timeout_minutes(minutes))
            .unwrap_or(DEFAULT_IDLE_TIMEOUT_MINUTES),
    )
}

fn parse_audio_offset(raw: Option<&str>) -> i32 {
    raw.and_then(|value| value.trim().parse::<i32>().ok())
        .filter(|&offset_ms| is_valid_audio_offset_ms(offset_ms))
        .unwrap_or(0)
}

fn meta_value(conn: &Connection, key: &str) -> Result<Option<String>, ButterfinError> {
    conn.query_row(
        "SELECT value FROM meta WHERE key = ?1",
        params![key],
        |row| row.get(0),
    )
    .optional()
    .map_err(storage_err)
}

fn enable_wal_mode(conn: &Connection) -> Result<(), ButterfinError> {
    let mut attempts = 0;
    loop {
        match conn.pragma_update(None, "journal_mode", "WAL") {
            Ok(()) => return Ok(()),
            Err(err) if is_database_busy(&err) && attempts < 20 => {
                attempts += 1;
                std::thread::sleep(Duration::from_millis(10));
            }
            Err(err) => return Err(storage_err(err)),
        }
    }
}

fn is_database_busy(err: &rusqlite::Error) -> bool {
    matches!(
        err,
        rusqlite::Error::SqliteFailure(sqlite_err, _)
            if sqlite_err.code == rusqlite::ErrorCode::DatabaseBusy
    )
}

fn storage_err(err: rusqlite::Error) -> ButterfinError {
    ButterfinError::Storage {
        reason: err.to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::domain::{
        CardAspect, CardBadge, CardClickAction, CriticRating, ItemMetadata, LibraryFilters,
        LibraryKind, LibrarySortBy, LibrarySummary, MediaCard, MediaRail, RailKind, SortOrder,
        WatchStatusFilter,
    };

    fn sample_home_feed() -> HomeFeed {
        HomeFeed {
            libraries: vec![
                LibrarySummary {
                    id: "lib-mov".into(),
                    name: "Movies".into(),
                    kind: LibraryKind::Movies,
                },
                LibrarySummary {
                    id: "lib-tv".into(),
                    name: "Shows".into(),
                    kind: LibraryKind::TvShows,
                },
            ],
            rails: vec![
                MediaRail {
                    id: "continue-watching".into(),
                    kind: RailKind::ContinueWatching,
                    items: vec![MediaCard {
                        id: "item-1".into(),
                        title: "Andor".into(),
                        subtitle: Some(ItemSubtitle::Episode {
                            season_number: Some(1),
                            episode_number: Some(1),
                            episode_title: Some("Kassa".into()),
                        }),
                        metadata: ItemMetadata {
                            year: None,
                            runtime_minutes: Some(42),
                            community_rating: Some(8.4),
                            critic_rating: Some(CriticRating {
                                score: 96,
                                is_fresh: true,
                            }),
                            official_rating: Some("TV-14".into()),
                        },
                        overview: Some("Cassian searches for his sister.".into()),
                        badge: Some(CardBadge::RemainingMinutes { minutes: 21 }),
                        kind: MediaKind::Episode,
                        aspect: CardAspect::Backdrop,
                        click_action: CardClickAction::Play,
                        series_id: Some("ser-1".into()),
                        series_name: Some("Andor".into()),
                        image_url: Some(
                            "https://jellyfin.example.com/Items/item-1/Images/Backdrop/0?maxWidth=480"
                                .into(),
                        ),
                        backdrop_url: Some(
                            "https://jellyfin.example.com/Items/item-1/Images/Backdrop/0?maxWidth=1280"
                                .into(),
                        ),
                        progress_fraction: Some(0.5),
                        can_resume: true,
                        is_played: false,
                        is_favorite: true,
                    }],
                },
                MediaRail {
                    id: "latest-lib-mov".into(),
                    kind: RailKind::Latest {
                        library_id: "lib-mov".into(),
                        library_name: "Movies".into(),
                    },
                    items: Vec::new(),
                },
            ],
            is_offline: false,
        }
    }

    fn sample_session() -> ActiveSession {
        let server_url = ServerUrl::parse("https://jellyfin.example.com").unwrap();
        let endpoints = ServerEndpoints::from_single(server_url);
        ActiveSession {
            account_id: ActiveSession::account_id_for("srv-1", "usr-1"),
            server_url: endpoints.active_url,
            local_url: endpoints.local_url,
            remote_url: endpoints.remote_url,
            active_endpoint_kind: endpoints.active_kind,
            server_name: "Home".into(),
            server_id: "srv-1".into(),
            user_id: "usr-1".into(),
            username: "alice".into(),
            avatar_url: None,
            access_token: "secret-tok".into(),
            has_pin: false,
        }
    }

    fn make_session(
        server_id: &str,
        server_name: &str,
        server_url: &str,
        user_id: &str,
        username: &str,
        avatar_url: Option<&str>,
        access_token: &str,
    ) -> ActiveSession {
        let parsed = ServerUrl::parse(server_url).unwrap();
        let endpoints = ServerEndpoints::from_single(parsed);
        ActiveSession {
            account_id: ActiveSession::account_id_for(server_id, user_id),
            server_url: endpoints.active_url,
            local_url: endpoints.local_url,
            remote_url: endpoints.remote_url,
            active_endpoint_kind: endpoints.active_kind,
            server_name: server_name.into(),
            server_id: server_id.into(),
            user_id: user_id.into(),
            username: username.into(),
            avatar_url: avatar_url.map(str::to_owned),
            access_token: access_token.into(),
            has_pin: false,
        }
    }

    fn table_exists(conn: &Connection, table: &str) -> bool {
        let found: Option<String> = conn
            .query_row(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?1",
                params![table],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        found.is_some()
    }

    fn read_user_version(conn: &Connection) -> u32 {
        conn.pragma_query_value(None, "user_version", |row| row.get(0))
            .unwrap()
    }

    #[test]
    fn fresh_open_initializes_schema_pragmas_and_passes_integrity_checks() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();

        let store = SqliteStore::open(data_dir).unwrap();
        let state = store.lock().unwrap();
        let conn = &state.conn;

        assert_eq!(read_user_version(conn), migrations::LATEST_VERSION);

        let journal_mode: String = conn
            .pragma_query_value(None, "journal_mode", |row| row.get(0))
            .unwrap();
        assert_eq!(journal_mode.to_ascii_lowercase(), "wal");

        let synchronous: i64 = conn
            .pragma_query_value(None, "synchronous", |row| row.get(0))
            .unwrap();
        assert_eq!(synchronous, 1);

        let foreign_keys: i64 = conn
            .pragma_query_value(None, "foreign_keys", |row| row.get(0))
            .unwrap();
        assert_eq!(foreign_keys, 1);

        let mut integrity_stmt = conn.prepare("PRAGMA integrity_check").unwrap();
        let integrity: Vec<String> = integrity_stmt
            .query_map([], |row| row.get(0))
            .unwrap()
            .collect::<Result<_, _>>()
            .unwrap();
        assert_eq!(integrity, vec!["ok".to_string()]);

        let mut fk_stmt = conn.prepare("PRAGMA foreign_key_check").unwrap();
        let fk_violations: Vec<String> = fk_stmt
            .query_map([], |row| row.get(0))
            .unwrap()
            .collect::<Result<_, _>>()
            .unwrap();
        assert!(fk_violations.is_empty());
    }

    #[test]
    fn persists_device_id_session_and_home_feed_round_trip() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();

        let store1 = SqliteStore::open(data_dir).unwrap();
        let first_device_id = store1.device_id().unwrap();
        assert!(!first_device_id.is_empty());
        assert!(store1.session().unwrap().is_none());

        let session = sample_session();
        store1.save_session(&session).unwrap();

        let feed = sample_home_feed();
        store1.save_home_cache("srv-1:usr-1:tv", &feed).unwrap();
        drop(store1);

        let store2 = SqliteStore::open(data_dir).unwrap();
        assert_eq!(store2.device_id().unwrap(), first_device_id);
        assert_eq!(store2.session().unwrap(), Some(session.clone()));
        assert_eq!(store2.home_cache("srv-1:usr-1:tv").unwrap(), Some(feed));

        store2.remove_account(&session.account_id).unwrap();
        store2.remove_account(&session.account_id).unwrap();
        assert!(store2.session().unwrap().is_none());
        assert_eq!(store2.home_cache("srv-1:usr-1:tv").unwrap(), None);
    }

    #[test]
    fn migrates_older_schema_by_clearing_incompatible_home_cache() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES
                     ('device_id', 'existing-dev-id'),
                     ('accent_palette', 'sage'),
                     ('max_bitrate_bps', '20000000'),
                     ('seek_back_seconds', '15'),
                     ('seek_forward_seconds', '45');
                 CREATE TABLE active_session (
                     id INTEGER PRIMARY KEY CHECK (id = 1),
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     access_token TEXT NOT NULL
                 );
                 INSERT INTO active_session
                     (id, server_url, server_name, server_id, user_id, username, access_token)
                 VALUES
                     (1, 'https://jellyfin.example.com', 'Home', 'srv-1', 'usr-1', 'alice', 'secret-tok');
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 INSERT INTO home_cache (cache_key, payload_json, updated_at)
                 VALUES ('srv-1:usr-1:tv', '{\"libraries\":[],\"rails\":[{\"id\":\"continue-watching\",\"title\":\"Continue Watching\"}]}', 1700000000);
                 PRAGMA user_version = 2;",
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            read_user_version(&store.lock().unwrap().conn),
            migrations::LATEST_VERSION
        );
        assert_eq!(store.device_id().unwrap(), "existing-dev-id");
        assert_eq!(store.session().unwrap(), Some(sample_session()));
        assert_eq!(
            store.settings().unwrap(),
            AppSettings {
                accent: AccentPalette::Sage,
                max_bitrate_bps: Some(20_000_000),
                seek_back_seconds: 15,
                seek_forward_seconds: 45,
                subtitle_style: SubtitleStyle::default(),
                segment_skip_preferences: SegmentSkipPreferences::default(),
                auto_play_next_episode: true,
                idle_timeout_minutes: Some(DEFAULT_IDLE_TIMEOUT_MINUTES),
                startup_behavior: StartupBehavior::AutoSignInLastUser,
                match_frame_rate_mode: MatchFrameRateMode::Off,
                audio_offset_ms: 0,
                audio_normalization_mode: AudioNormalizationMode::Off,
                time_format: TimeFormatPreference::System,
                date_format: DateFormatPreference::System,
                download_quality: DownloadQuality::Balanced720p,
                download_wifi_only: true,
                delete_download_after_watching: false,
            }
        );
        assert_eq!(store.home_cache("srv-1:usr-1:tv").unwrap(), None);

        let feed = sample_home_feed();
        store.save_home_cache("srv-1:usr-1:tv", &feed).unwrap();
        drop(store);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.home_cache("srv-1:usr-1:tv").unwrap(), Some(feed));
    }

    #[test]
    fn migrating_v5_db_clears_stale_home_cache_while_preserving_session_meta_and_library_prefs() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");
        let saved_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::DateAdded,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Unwatched,
                favorites_only: true,
                genres: vec!["Sci-Fi".into()],
                ..LibraryFilters::default()
            },
        };
        let prefs_json = serde_json::to_string(&saved_prefs).unwrap();
        let stale_v5_home_json = r#"{"libraries":[],"rails":[{"id":"continue-watching","kind":"ContinueWatching","items":[{"id":"item-1","title":"Andor","subtitle":null,"metadata":{"year":null,"runtime_minutes":42,"community_rating":null,"official_rating":null},"overview":null,"badge":null,"kind":"Episode","aspect":"Backdrop","click_action":"Play","series_id":"ser-1","image_url":null,"backdrop_url":null,"progress_fraction":0.5,"is_played":false,"is_favorite":false}]}]}"#;

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES
                     ('device_id', 'v5-dev-id'),
                     ('accent_palette', 'coral');
                 CREATE TABLE active_session (
                     id INTEGER PRIMARY KEY CHECK (id = 1),
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     access_token TEXT NOT NULL
                 );
                 INSERT INTO active_session
                     (id, server_url, server_name, server_id, user_id, username, access_token)
                 VALUES
                     (1, 'https://jellyfin.example.com', 'Home', 'srv-1', 'usr-1', 'alice', 'secret-tok');
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 PRAGMA user_version = 5;",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO home_cache (cache_key, payload_json, updated_at) VALUES (?1, ?2, ?3)",
                params!["srv-1:usr-1:tv", stale_v5_home_json, 1_700_000_500_i64],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES (?1, ?2, ?3, ?4)",
                params!["srv-1", "usr-1", "lib-mov", prefs_json],
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            read_user_version(&store.lock().unwrap().conn),
            migrations::LATEST_VERSION
        );
        assert_eq!(store.device_id().unwrap(), "v5-dev-id");
        assert_eq!(store.settings().unwrap().accent, AccentPalette::Coral);
        assert_eq!(store.session().unwrap(), Some(sample_session()));
        assert_eq!(store.home_cache("srv-1:usr-1:tv").unwrap(), None);
        assert_eq!(
            store
                .library_view_preferences("srv-1", "usr-1")
                .unwrap()
                .get("lib-mov"),
            Some(&saved_prefs)
        );

        let feed = sample_home_feed();
        store.save_home_cache("srv-1:usr-1:tv", &feed).unwrap();
        drop(store);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.home_cache("srv-1:usr-1:tv").unwrap(), Some(feed));
    }

    #[test]
    fn migrating_v6_db_moves_active_session_into_servers_and_accounts_and_preserves_data() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");
        let feed = sample_home_feed();
        let feed_json = serde_json::to_string(&feed).unwrap();
        let saved_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::DateAdded,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Unwatched,
                favorites_only: true,
                genres: vec!["Sci-Fi".into()],
                ..LibraryFilters::default()
            },
        };
        let prefs_json = serde_json::to_string(&saved_prefs).unwrap();
        let original_updated_at = 1_700_000_123_i64;

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES
                     ('device_id', 'v6-dev-id'),
                     ('accent_palette', 'amber');
                 CREATE TABLE active_session (
                     id INTEGER PRIMARY KEY CHECK (id = 1),
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     access_token TEXT NOT NULL
                 );
                 INSERT INTO active_session
                     (id, server_url, server_name, server_id, user_id, username, access_token)
                 VALUES
                     (1, 'https://jellyfin.example.com', 'Home', 'srv-1', 'usr-1', 'alice', 'secret-tok');
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 PRAGMA user_version = 6;",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO home_cache (cache_key, payload_json, updated_at) VALUES (?1, ?2, ?3)",
                params!["srv-1:usr-1:tv", feed_json, original_updated_at],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES (?1, ?2, ?3, ?4)",
                params!["srv-1", "usr-1", "lib-mov", prefs_json],
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        {
            let state = store.lock().unwrap();
            let conn = &state.conn;
            assert_eq!(read_user_version(conn), migrations::LATEST_VERSION);
            assert!(!table_exists(conn, "active_session"));
            assert!(table_exists(conn, "servers"));
            assert!(table_exists(conn, "accounts"));
            assert_eq!(
                meta_value(conn, ACTIVE_ACCOUNT_ID_KEY).unwrap().as_deref(),
                Some("srv-1:usr-1")
            );
        }

        assert_eq!(store.device_id().unwrap(), "v6-dev-id");
        assert_eq!(store.settings().unwrap().accent, AccentPalette::Amber);
        assert_eq!(store.session().unwrap(), Some(sample_session()));
        assert_eq!(
            store.saved_servers().unwrap(),
            vec![SavedServer {
                server_id: "srv-1".into(),
                server_name: "Home".into(),
                server_url: "https://jellyfin.example.com".into(),
                local_url: None,
                remote_url: Some("https://jellyfin.example.com".into()),
                active_endpoint_kind: crate::domain::ServerEndpointKind::Remote,
            }]
        );
        assert_eq!(
            store.saved_accounts().unwrap(),
            vec![SavedAccount {
                account_id: "srv-1:usr-1".into(),
                server_id: "srv-1".into(),
                server_name: "Home".into(),
                server_url: "https://jellyfin.example.com".into(),
                user_id: "usr-1".into(),
                username: "alice".into(),
                avatar_url: None,
                is_active: true,
                has_pin: false,
            }]
        );
        assert_eq!(store.home_cache("srv-1:usr-1:tv").unwrap(), None);
        store.save_home_cache("srv-1:usr-1:tv", &feed).unwrap();
        assert_eq!(store.home_cache("srv-1:usr-1:tv").unwrap(), Some(feed));
        assert_eq!(
            store
                .library_view_preferences("srv-1", "usr-1")
                .unwrap()
                .get("lib-mov"),
            Some(&saved_prefs)
        );

        let empty_tmp = tempfile::tempdir().unwrap();
        let empty_dir = empty_tmp.path().to_str().unwrap();
        {
            let conn = Connection::open(empty_tmp.path().join("butterfin.db")).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES ('device_id', 'v6-empty-dev');
                 CREATE TABLE active_session (
                     id INTEGER PRIMARY KEY CHECK (id = 1),
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     access_token TEXT NOT NULL
                 );
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 PRAGMA user_version = 6;",
            )
            .unwrap();
        }
        let empty_store = SqliteStore::open(empty_dir).unwrap();
        assert_eq!(empty_store.session().unwrap(), None);
        assert!(empty_store.saved_accounts().unwrap().is_empty());
        assert!(empty_store.saved_servers().unwrap().is_empty());
        assert!(!table_exists(
            &empty_store.lock().unwrap().conn,
            "active_session"
        ));
        assert_eq!(
            meta_value(&empty_store.lock().unwrap().conn, ACTIVE_ACCOUNT_ID_KEY).unwrap(),
            None
        );
    }

    #[test]
    fn migrating_v8_db_clears_stale_next_up_home_cache_while_preserving_accounts_pins_and_prefs() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");
        let saved_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::ReleaseDate,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters::default(),
        };
        let prefs_json = serde_json::to_string(&saved_prefs).unwrap();
        let stored_pin = crate::domain::pin::hash_pin("1357").unwrap();
        let stale_v8_home_json =
            r#"{"libraries":[],"rails":[{"id":"next-up","kind":"NextUp","items":[]}]}"#;

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES
                     ('device_id', 'v8-dev-id'),
                     ('active_account_id', 'srv-1:usr-1');
                 CREATE TABLE servers (
                     server_id TEXT PRIMARY KEY,
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL
                 );
                 INSERT INTO servers (server_id, server_url, server_name, last_used_at)
                 VALUES ('srv-1', 'https://jellyfin.example.com', 'Home', 1700000000);
                 CREATE TABLE accounts (
                     account_id TEXT PRIMARY KEY,
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     avatar_url TEXT,
                     access_token TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL,
                     pin_hash TEXT,
                     pin_salt TEXT
                 );
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 PRAGMA user_version = 8;",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO accounts
                     (account_id, server_id, user_id, username, avatar_url, access_token, last_used_at, pin_hash, pin_salt)
                 VALUES
                     ('srv-1:usr-1', 'srv-1', 'usr-1', 'alice', NULL, 'secret-tok', 1700000000, ?1, ?2)",
                params![stored_pin.hash_hex, stored_pin.salt_hex],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO home_cache (cache_key, payload_json, updated_at) VALUES (?1, ?2, ?3)",
                params!["srv-1:usr-1:tv", stale_v8_home_json, 1_700_000_800_i64],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES (?1, ?2, ?3, ?4)",
                params!["srv-1", "usr-1", "lib-mov", prefs_json],
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            read_user_version(&store.lock().unwrap().conn),
            migrations::LATEST_VERSION
        );
        assert_eq!(store.device_id().unwrap(), "v8-dev-id");
        let mut expected_session = sample_session();
        expected_session.has_pin = true;
        assert_eq!(store.session().unwrap(), Some(expected_session));
        assert_eq!(store.account_pin("srv-1:usr-1").unwrap(), Some(stored_pin));
        assert_eq!(store.home_cache("srv-1:usr-1:tv").unwrap(), None);
        assert_eq!(
            store
                .library_view_preferences("srv-1", "usr-1")
                .unwrap()
                .get("lib-mov"),
            Some(&saved_prefs)
        );
    }

    #[test]
    fn reopening_migrated_db_is_idempotent() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();

        let store = SqliteStore::open(data_dir).unwrap();
        let device_id = store.device_id().unwrap();
        let session = sample_session();
        let settings = AppSettings {
            accent: AccentPalette::Sage,
            max_bitrate_bps: Some(15_000_000),
            seek_back_seconds: 10,
            seek_forward_seconds: 30,
            subtitle_style: SubtitleStyle::default(),
            segment_skip_preferences: SegmentSkipPreferences::default(),
            auto_play_next_episode: false,
            idle_timeout_minutes: Some(10),
            startup_behavior: StartupBehavior::ShowProfilePicker,
            match_frame_rate_mode: MatchFrameRateMode::SeamlessOnly,
            audio_offset_ms: -125,
            audio_normalization_mode: AudioNormalizationMode::DialogueBoost,
            time_format: TimeFormatPreference::Hour24,
            date_format: DateFormatPreference::Iso8601,
            download_quality: DownloadQuality::Balanced720p,
            download_wifi_only: true,
            delete_download_after_watching: false,
        };
        let feed = sample_home_feed();
        store.save_session(&session).unwrap();
        store.save_settings(&settings).unwrap();
        store.save_home_cache("srv-1:usr-1:tv", &feed).unwrap();
        drop(store);

        for _ in 0..2 {
            let reopened = SqliteStore::open(data_dir).unwrap();
            assert_eq!(
                read_user_version(&reopened.lock().unwrap().conn),
                migrations::LATEST_VERSION
            );
            assert_eq!(reopened.device_id().unwrap(), device_id);
            assert_eq!(reopened.session().unwrap(), Some(session.clone()));
            assert_eq!(reopened.settings().unwrap(), settings);
            assert_eq!(
                reopened.home_cache("srv-1:usr-1:tv").unwrap(),
                Some(feed.clone())
            );
        }
    }

    #[test]
    fn opening_db_with_newer_schema_version_fails_with_storage_error() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");

        let store = SqliteStore::open(data_dir).unwrap();
        drop(store);

        let future_version = migrations::LATEST_VERSION + 1;
        {
            let conn = Connection::open(&db_path).unwrap();
            conn.pragma_update(None, "user_version", future_version)
                .unwrap();
        }

        assert!(matches!(
            SqliteStore::open(data_dir),
            Err(ButterfinError::Storage { .. })
        ));

        let conn = Connection::open(&db_path).unwrap();
        assert_eq!(read_user_version(&conn), future_version);
    }

    #[test]
    fn concurrent_opens_on_fresh_dir_succeed_without_wiping_data() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap().to_string();
        let worker_count = 4;
        let barrier = std::sync::Arc::new(std::sync::Barrier::new(worker_count));

        let handles: Vec<_> = (0..worker_count)
            .map(|idx| {
                let dir = data_dir.clone();
                let barrier = std::sync::Arc::clone(&barrier);
                std::thread::spawn(move || {
                    barrier.wait();
                    let store = SqliteStore::open(&dir).unwrap();
                    assert_eq!(
                        read_user_version(&store.lock().unwrap().conn),
                        migrations::LATEST_VERSION
                    );
                    store
                        .save_home_cache(&format!("srv-1:usr-{idx}:tv"), &sample_home_feed())
                        .unwrap();
                })
            })
            .collect();

        for handle in handles {
            handle.join().unwrap();
        }

        let reopened = SqliteStore::open(&data_dir).unwrap();
        let state = reopened.lock().unwrap();
        let conn = &state.conn;
        assert_eq!(read_user_version(conn), migrations::LATEST_VERSION);
        let mut integrity_stmt = conn.prepare("PRAGMA integrity_check").unwrap();
        let integrity: Vec<String> = integrity_stmt
            .query_map([], |row| row.get(0))
            .unwrap()
            .collect::<Result<_, _>>()
            .unwrap();
        assert_eq!(integrity, vec!["ok".to_string()]);
        drop(integrity_stmt);
        drop(state);

        let expected = sample_home_feed();
        for idx in 0..worker_count {
            assert_eq!(
                reopened.home_cache(&format!("srv-1:usr-{idx}:tv")).unwrap(),
                Some(expected.clone())
            );
        }
    }

    #[test]
    fn persists_settings_across_reopen_and_sign_out() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();

        let store1 = SqliteStore::open(data_dir).unwrap();
        assert_eq!(store1.settings().unwrap(), AppSettings::default());

        let session = sample_session();
        store1.save_session(&session).unwrap();

        let custom = AppSettings {
            accent: AccentPalette::Sage,
            max_bitrate_bps: Some(20_000_000),
            seek_back_seconds: 15,
            seek_forward_seconds: 45,
            subtitle_style: SubtitleStyle {
                size: SubtitleSize::ExtraLarge,
                color: SubtitleColor::Yellow,
                background: SubtitleBackground::Opaque,
                edge: SubtitleEdge::Outline,
                position: SubtitlePosition::Raised,
            },
            segment_skip_preferences: SegmentSkipPreferences {
                intro: SegmentSkipMode::AutoSkip,
                recap: SegmentSkipMode::Off,
                outro: SegmentSkipMode::Ask,
                preview: SegmentSkipMode::AutoSkip,
                commercial: SegmentSkipMode::Off,
            },
            auto_play_next_episode: false,
            idle_timeout_minutes: None,
            startup_behavior: StartupBehavior::ShowProfilePicker,
            match_frame_rate_mode: MatchFrameRateMode::Always,
            audio_offset_ms: -250,
            audio_normalization_mode: AudioNormalizationMode::NightMode,
            time_format: TimeFormatPreference::Hour24,
            date_format: DateFormatPreference::DayMonthYear,
            download_quality: DownloadQuality::High1080p,
            download_wifi_only: false,
            delete_download_after_watching: true,
        };
        store1.save_settings(&custom).unwrap();
        store1.remove_account(&session.account_id).unwrap();
        drop(store1);

        let store2 = SqliteStore::open(data_dir).unwrap();
        assert_eq!(store2.settings().unwrap(), custom);
        let conn = Connection::open(tmp.path().join("butterfin.db")).unwrap();
        let idle_off_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![IDLE_TIMEOUT_MINUTES_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(idle_off_row.as_deref(), Some(IDLE_TIMEOUT_OFF_VALUE));
        let frame_rate_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![MATCH_FRAME_RATE_MODE_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(frame_rate_row.as_deref(), Some("always"));
        let audio_offset_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![AUDIO_OFFSET_MS_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(audio_offset_row.as_deref(), Some("-250"));
        let norm_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![AUDIO_NORMALIZATION_MODE_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(norm_row.as_deref(), Some("night_mode"));
        let time_format_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![TIME_FORMAT_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(time_format_row.as_deref(), Some("hour_24"));
        let date_format_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![DATE_FORMAT_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(date_format_row.as_deref(), Some("day_month_year"));
        drop(conn);

        let cleared_bitrate = AppSettings {
            accent: AccentPalette::Lavender,
            max_bitrate_bps: None,
            seek_back_seconds: 5,
            seek_forward_seconds: 60,
            subtitle_style: SubtitleStyle {
                size: SubtitleSize::Small,
                color: SubtitleColor::Cyan,
                background: SubtitleBackground::None,
                edge: SubtitleEdge::None,
                position: SubtitlePosition::Low,
            },
            segment_skip_preferences: SegmentSkipPreferences {
                intro: SegmentSkipMode::Off,
                recap: SegmentSkipMode::AutoSkip,
                outro: SegmentSkipMode::AutoSkip,
                preview: SegmentSkipMode::Ask,
                commercial: SegmentSkipMode::AutoSkip,
            },
            auto_play_next_episode: true,
            idle_timeout_minutes: Some(15),
            startup_behavior: StartupBehavior::AutoSignInLastUser,
            match_frame_rate_mode: MatchFrameRateMode::SeamlessOnly,
            audio_offset_ms: 0,
            audio_normalization_mode: AudioNormalizationMode::DialogueBoost,
            time_format: TimeFormatPreference::Hour12,
            date_format: DateFormatPreference::MonthDayYear,
            download_quality: DownloadQuality::Compact720p,
            download_wifi_only: true,
            delete_download_after_watching: false,
        };
        store2.save_settings(&cleared_bitrate).unwrap();
        drop(store2);

        let store3 = SqliteStore::open(data_dir).unwrap();
        assert_eq!(store3.settings().unwrap(), cleared_bitrate);
        let conn = Connection::open(tmp.path().join("butterfin.db")).unwrap();
        let bitrate_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![MAX_BITRATE_BPS_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(bitrate_row, None);
        let cleared_offset_row: Option<String> = conn
            .query_row(
                "SELECT value FROM meta WHERE key = ?1",
                params![AUDIO_OFFSET_MS_KEY],
                |row| row.get(0),
            )
            .optional()
            .unwrap();
        assert_eq!(cleared_offset_row, None);
    }

    #[test]
    fn falls_back_to_defaults_on_corrupt_settings_meta_values() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");

        let store = SqliteStore::open(data_dir).unwrap();
        drop(store);

        let conn = Connection::open(&db_path).unwrap();
        upsert_meta(&conn, ACCENT_PALETTE_KEY, "neon-invalid").unwrap();
        upsert_meta(&conn, MAX_BITRATE_BPS_KEY, "not-a-number").unwrap();
        upsert_meta(&conn, SEEK_BACK_SECONDS_KEY, "bad").unwrap();
        upsert_meta(&conn, SEEK_FORWARD_SECONDS_KEY, "-5").unwrap();
        upsert_meta(&conn, SUBTITLE_SIZE_KEY, "huge").unwrap();
        upsert_meta(&conn, SUBTITLE_COLOR_KEY, "rainbow").unwrap();
        upsert_meta(&conn, SUBTITLE_BACKGROUND_KEY, "glass").unwrap();
        upsert_meta(&conn, SUBTITLE_EDGE_KEY, "bevel").unwrap();
        upsert_meta(&conn, SUBTITLE_POSITION_KEY, "center").unwrap();
        upsert_meta(&conn, SEGMENT_SKIP_INTRO_KEY, "always").unwrap();
        upsert_meta(&conn, SEGMENT_SKIP_RECAP_KEY, "123").unwrap();
        upsert_meta(&conn, SEGMENT_SKIP_OUTRO_KEY, "").unwrap();
        upsert_meta(&conn, SEGMENT_SKIP_PREVIEW_KEY, "skip").unwrap();
        upsert_meta(&conn, SEGMENT_SKIP_COMMERCIAL_KEY, "invalid").unwrap();
        upsert_meta(&conn, AUTO_PLAY_NEXT_EPISODE_KEY, "maybe").unwrap();
        upsert_meta(&conn, IDLE_TIMEOUT_MINUTES_KEY, "never").unwrap();
        upsert_meta(&conn, STARTUP_BEHAVIOR_KEY, "always_ask").unwrap();
        upsert_meta(&conn, MATCH_FRAME_RATE_MODE_KEY, "auto").unwrap();
        upsert_meta(&conn, AUDIO_OFFSET_MS_KEY, "bad").unwrap();
        upsert_meta(&conn, AUDIO_NORMALIZATION_MODE_KEY, "cinema_loud").unwrap();
        upsert_meta(&conn, TIME_FORMAT_KEY, "military").unwrap();
        upsert_meta(&conn, DATE_FORMAT_KEY, "rfc2822").unwrap();
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.settings().unwrap(), AppSettings::default());
        drop(reopened);

        let conn = Connection::open(&db_path).unwrap();
        upsert_meta(&conn, MAX_BITRATE_BPS_KEY, "0").unwrap();
        upsert_meta(&conn, SEEK_BACK_SECONDS_KEY, "4").unwrap();
        upsert_meta(&conn, SEEK_FORWARD_SECONDS_KEY, "121").unwrap();
        upsert_meta(&conn, AUTO_PLAY_NEXT_EPISODE_KEY, "").unwrap();
        upsert_meta(&conn, IDLE_TIMEOUT_MINUTES_KEY, "0").unwrap();
        upsert_meta(&conn, STARTUP_BEHAVIOR_KEY, "").unwrap();
        upsert_meta(&conn, MATCH_FRAME_RATE_MODE_KEY, "").unwrap();
        upsert_meta(&conn, AUDIO_OFFSET_MS_KEY, "-5001").unwrap();
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.settings().unwrap(), AppSettings::default());
        drop(reopened);

        let conn = Connection::open(&db_path).unwrap();
        upsert_meta(&conn, IDLE_TIMEOUT_MINUTES_KEY, "61").unwrap();
        upsert_meta(&conn, AUDIO_OFFSET_MS_KEY, "5001").unwrap();
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            reopened.settings().unwrap().idle_timeout_minutes,
            Some(DEFAULT_IDLE_TIMEOUT_MINUTES)
        );
        assert_eq!(reopened.settings().unwrap().audio_offset_ms, 0);
        drop(reopened);

        let conn = Connection::open(&db_path).unwrap();
        upsert_meta(&conn, AUTO_PLAY_NEXT_EPISODE_KEY, "  FALSE \n").unwrap();
        upsert_meta(&conn, IDLE_TIMEOUT_MINUTES_KEY, "  OFF \n").unwrap();
        upsert_meta(&conn, STARTUP_BEHAVIOR_KEY, "  SHOW_PROFILE_PICKER \n").unwrap();
        upsert_meta(&conn, MATCH_FRAME_RATE_MODE_KEY, "  SEAMLESS_ONLY \n").unwrap();
        upsert_meta(&conn, AUDIO_OFFSET_MS_KEY, "  +175 \n").unwrap();
        upsert_meta(&conn, AUDIO_NORMALIZATION_MODE_KEY, "  DIALOGUE_BOOST \n").unwrap();
        upsert_meta(&conn, TIME_FORMAT_KEY, "  HOUR_12 \n").unwrap();
        upsert_meta(&conn, DATE_FORMAT_KEY, "  ISO_8601 \n").unwrap();
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert!(!reopened.settings().unwrap().auto_play_next_episode);
        assert_eq!(reopened.settings().unwrap().idle_timeout_minutes, None);
        assert_eq!(
            reopened.settings().unwrap().startup_behavior,
            StartupBehavior::ShowProfilePicker
        );
        assert_eq!(
            reopened.settings().unwrap().match_frame_rate_mode,
            MatchFrameRateMode::SeamlessOnly
        );
        assert_eq!(reopened.settings().unwrap().audio_offset_ms, 175);
        assert_eq!(
            reopened.settings().unwrap().audio_normalization_mode,
            AudioNormalizationMode::DialogueBoost
        );
        assert_eq!(
            reopened.settings().unwrap().time_format,
            TimeFormatPreference::Hour12
        );
        assert_eq!(
            reopened.settings().unwrap().date_format,
            DateFormatPreference::Iso8601
        );
    }

    #[test]
    fn persists_library_view_preferences_isolated_by_session_and_cleans_up_on_removal() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");

        let movies_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::DateAdded,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Unwatched,
                favorites_only: true,
                genres: vec!["Sci-Fi".into(), "Drama".into()],
                years: vec![2024, 2021],
                official_ratings: vec!["PG-13".into()],
                tags: vec!["4k".into()],
                starts_with: Some("D".into()),
            },
        };
        let shows_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::CommunityRating,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Resumable,
                ..LibraryFilters::default()
            },
        };
        let other_user_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::Runtime,
            sort_order: SortOrder::Ascending,
            filters: LibraryFilters::default(),
        };
        let colon_collision_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::Random,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters::default(),
        };

        let store1 = SqliteStore::open(data_dir).unwrap();
        let server_url = ServerUrl::parse("https://jellyfin.example.com").unwrap();
        let endpoints = ServerEndpoints::from_single(server_url);
        let session = ActiveSession {
            account_id: ActiveSession::account_id_for("srv:1", "usr:a"),
            server_url: endpoints.active_url,
            local_url: endpoints.local_url,
            remote_url: endpoints.remote_url,
            active_endpoint_kind: endpoints.active_kind,
            server_name: "Home".into(),
            server_id: "srv:1".into(),
            user_id: "usr:a".into(),
            username: "alice".into(),
            avatar_url: None,
            access_token: "secret-tok".into(),
            has_pin: false,
        };
        store1.save_session(&session).unwrap();
        store1
            .save_library_view_preferences("srv:1", "usr:a", "lib-movies", &movies_prefs)
            .unwrap();
        store1
            .save_library_view_preferences("srv:1", "usr:a", "lib-shows", &shows_prefs)
            .unwrap();
        store1
            .save_library_view_preferences("srv:1", "usr:b", "lib-movies", &other_user_prefs)
            .unwrap();
        store1
            .save_library_view_preferences("srv", "1:usr:a", "lib-movies", &colon_collision_prefs)
            .unwrap();
        drop(store1);

        let store2 = SqliteStore::open(data_dir).unwrap();
        let loaded_a = store2.library_view_preferences("srv:1", "usr:a").unwrap();
        assert_eq!(loaded_a.len(), 2);
        assert_eq!(loaded_a.get("lib-movies"), Some(&movies_prefs));
        assert_eq!(loaded_a.get("lib-shows"), Some(&shows_prefs));

        let loaded_b = store2.library_view_preferences("srv:1", "usr:b").unwrap();
        assert_eq!(loaded_b.len(), 1);
        assert_eq!(loaded_b.get("lib-movies"), Some(&other_user_prefs));

        let loaded_colon = store2.library_view_preferences("srv", "1:usr:a").unwrap();
        assert_eq!(loaded_colon.len(), 1);
        assert_eq!(loaded_colon.get("lib-movies"), Some(&colon_collision_prefs));

        store2
            .save_library_view_preferences(
                "srv:1",
                "usr:a",
                "lib-movies",
                &LibraryViewPreferences::default(),
            )
            .unwrap();
        let after_reset = store2.library_view_preferences("srv:1", "usr:a").unwrap();
        assert_eq!(after_reset.len(), 1);
        assert_eq!(after_reset.get("lib-movies"), None);
        assert_eq!(after_reset.get("lib-shows"), Some(&shows_prefs));

        {
            let conn = Connection::open(&db_path).unwrap();
            let movies_row: Option<String> = conn
                .query_row(
                    "SELECT payload_json FROM library_view_preferences
                     WHERE server_id = ?1 AND user_id = ?2 AND library_id = ?3",
                    params!["srv:1", "usr:a", "lib-movies"],
                    |row| row.get(0),
                )
                .optional()
                .unwrap();
            let shows_row: Option<String> = conn
                .query_row(
                    "SELECT payload_json FROM library_view_preferences
                     WHERE server_id = ?1 AND user_id = ?2 AND library_id = ?3",
                    params!["srv:1", "usr:a", "lib-shows"],
                    |row| row.get(0),
                )
                .optional()
                .unwrap();
            assert_eq!(movies_row, None);
            assert!(shows_row.is_some());
        }

        store2.remove_account(&session.account_id).unwrap();
        assert!(
            store2
                .library_view_preferences("srv:1", "usr:a")
                .unwrap()
                .is_empty()
        );
        assert_eq!(
            store2
                .library_view_preferences("srv:1", "usr:b")
                .unwrap()
                .get("lib-movies"),
            Some(&other_user_prefs)
        );
        assert_eq!(
            store2
                .library_view_preferences("srv", "1:usr:a")
                .unwrap()
                .get("lib-movies"),
            Some(&colon_collision_prefs)
        );

        store2.remove_server("srv:1").unwrap();
        assert!(
            store2
                .library_view_preferences("srv:1", "usr:b")
                .unwrap()
                .is_empty()
        );
        assert_eq!(
            store2
                .library_view_preferences("srv", "1:usr:a")
                .unwrap()
                .get("lib-movies"),
            Some(&colon_collision_prefs)
        );
    }

    #[test]
    fn ignores_corrupt_library_view_preferences_rows() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");

        let store = SqliteStore::open(data_dir).unwrap();
        let valid = LibraryViewPreferences {
            sort_by: LibrarySortBy::ReleaseDate,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters::default(),
        };
        store
            .save_library_view_preferences("srv-1", "usr-1", "lib-valid", &valid)
            .unwrap();
        drop(store);

        let conn = Connection::open(&db_path).unwrap();
        for (library_id, payload) in [
            ("lib-corrupt", "{not valid json"),
            (
                "lib-bad-letter",
                r#"{"sort_by":"DateAdded","filters":{"starts_with":"INVALID"}}"#,
            ),
            (
                "lib-partial",
                r#"{"sort_by":"CriticRating","filters":{"genres":[" Sci-Fi ","Sci-Fi"],"starts_with":"a"}}"#,
            ),
        ] {
            conn.execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES (?1, ?2, ?3, ?4)",
                params!["srv-1", "usr-1", library_id, payload],
            )
            .unwrap();
        }
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        let loaded = reopened.library_view_preferences("srv-1", "usr-1").unwrap();
        assert_eq!(loaded.len(), 2);
        assert_eq!(loaded.get("lib-valid"), Some(&valid));
        assert_eq!(
            loaded.get("lib-partial"),
            Some(&LibraryViewPreferences {
                sort_by: LibrarySortBy::CriticRating,
                sort_order: SortOrder::Ascending,
                filters: LibraryFilters {
                    genres: vec!["Sci-Fi".into()],
                    starts_with: Some("A".into()),
                    ..LibraryFilters::default()
                },
            })
        );
        assert_eq!(loaded.get("lib-corrupt"), None);
        assert_eq!(loaded.get("lib-bad-letter"), None);
    }

    #[test]
    fn manages_multi_account_multi_server_ordering_switching_and_scoped_removal() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let store = SqliteStore::open(data_dir).unwrap();

        let alice = make_session(
            "srv_1",
            "Home",
            "https://home.example.com",
            "usr_1",
            "Alice",
            Some("https://home.example.com/Users/usr_1/Images/Primary?tag=a1"),
            "tok-alice",
        );
        let bob = make_session(
            "srv_1",
            "Home",
            "https://home.example.com",
            "usr_2",
            "Bob",
            None,
            "tok-bob",
        );
        let carol = make_session(
            "srvX1",
            "Cabin",
            "https://cabin.example.com",
            "usrX1",
            "Carol",
            Some("https://cabin.example.com/Users/usrX1/Images/Primary?tag=c1"),
            "tok-carol",
        );

        store.save_session(&alice).unwrap();
        store.save_session(&bob).unwrap();
        store.save_session(&carol).unwrap();

        let feed = sample_home_feed();
        store
            .save_home_cache("srv_1:usr_1:tv:260x480x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srv_1:usr_2:tv:260x480x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srvX1:usrX1:tv:260x480x1280", &feed)
            .unwrap();

        assert_eq!(store.session().unwrap(), Some(carol.clone()));
        let accounts = store.saved_accounts().unwrap();
        assert_eq!(
            accounts
                .iter()
                .map(|a| (a.account_id.as_str(), a.is_active))
                .collect::<Vec<_>>(),
            vec![
                ("srvX1:usrX1", true),
                ("srv_1:usr_2", false),
                ("srv_1:usr_1", false),
            ]
        );
        assert_eq!(
            accounts[2].avatar_url.as_deref(),
            Some("https://home.example.com/Users/usr_1/Images/Primary?tag=a1")
        );
        assert_eq!(
            store
                .saved_servers()
                .unwrap()
                .iter()
                .map(|s| s.server_id.as_str())
                .collect::<Vec<_>>(),
            vec!["srvX1", "srv_1"]
        );

        let switched = store.set_active_account(&alice.account_id).unwrap();
        assert_eq!(switched, alice);
        assert_eq!(store.session().unwrap(), Some(alice.clone()));
        assert_eq!(
            store
                .saved_accounts()
                .unwrap()
                .iter()
                .map(|a| (a.account_id.as_str(), a.is_active))
                .collect::<Vec<_>>(),
            vec![
                ("srv_1:usr_1", true),
                ("srvX1:usrX1", false),
                ("srv_1:usr_2", false),
            ]
        );
        assert_eq!(
            store
                .saved_servers()
                .unwrap()
                .iter()
                .map(|s| s.server_id.as_str())
                .collect::<Vec<_>>(),
            vec!["srv_1", "srvX1"]
        );

        assert!(matches!(
            store.set_active_account("missing:account"),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert_eq!(store.session().unwrap(), Some(alice.clone()));

        let alice_refreshed = make_session(
            "srv_1",
            "Home Renamed",
            "https://home-lan.example.com",
            "usr_1",
            "Alice Updated",
            Some("https://home-lan.example.com/Users/usr_1/Images/Primary?tag=a2"),
            "tok-alice-2",
        );
        store.save_session(&alice_refreshed).unwrap();
        assert_eq!(store.saved_accounts().unwrap().len(), 3);
        let refreshed_bob = store.account_session(&bob.account_id).unwrap().unwrap();
        assert_eq!(refreshed_bob.server_name, "Home Renamed");
        assert_eq!(
            refreshed_bob.server_url.as_str(),
            "https://home-lan.example.com"
        );

        store.remove_account(&alice_refreshed.account_id).unwrap();
        assert_eq!(store.session().unwrap(), None);
        assert_eq!(
            store.home_cache("srv_1:usr_1:tv:260x480x1280").unwrap(),
            None
        );
        assert_eq!(
            store.home_cache("srv_1:usr_2:tv:260x480x1280").unwrap(),
            Some(feed.clone())
        );
        assert_eq!(
            store.home_cache("srvX1:usrX1:tv:260x480x1280").unwrap(),
            Some(feed.clone())
        );
        assert_eq!(store.saved_servers().unwrap().len(), 2);

        store.set_active_account(&carol.account_id).unwrap();
        store.remove_account(&bob.account_id).unwrap();
        assert_eq!(store.session().unwrap(), Some(carol.clone()));
        assert_eq!(
            store.home_cache("srv_1:usr_2:tv:260x480x1280").unwrap(),
            None
        );
        assert_eq!(
            store.home_cache("srvX1:usrX1:tv:260x480x1280").unwrap(),
            Some(feed.clone())
        );

        store.save_session(&alice_refreshed).unwrap();
        store
            .save_home_cache("srv_1:usr_1:tv:260x480x1280", &feed)
            .unwrap();
        store.set_active_account(&carol.account_id).unwrap();

        let removed_srv_1 = store.remove_server("srv_1").unwrap();
        assert_eq!(removed_srv_1, vec![alice_refreshed.clone()]);
        assert_eq!(store.session().unwrap(), Some(carol.clone()));
        assert_eq!(
            store.account_session(&alice_refreshed.account_id).unwrap(),
            None
        );
        assert_eq!(
            store.home_cache("srv_1:usr_1:tv:260x480x1280").unwrap(),
            None
        );
        assert_eq!(
            store.home_cache("srvX1:usrX1:tv:260x480x1280").unwrap(),
            Some(feed)
        );
        assert_eq!(store.saved_servers().unwrap().len(), 1);

        let removed_srv_x1 = store.remove_server("srvX1").unwrap();
        assert_eq!(removed_srv_x1, vec![carol]);
        assert_eq!(store.session().unwrap(), None);
        assert!(store.saved_accounts().unwrap().is_empty());
        assert!(store.saved_servers().unwrap().is_empty());
        assert_eq!(
            store.home_cache("srvX1:usrX1:tv:260x480x1280").unwrap(),
            None
        );

        let tie_zara = make_session(
            "srv-b",
            "Zeta Server",
            "https://zeta.example.com",
            "usr-z",
            "Zara",
            None,
            "tok-z",
        );
        let tie_alex = make_session(
            "srv-a",
            "Alpha Server",
            "https://alpha.example.com",
            "usr-a",
            "Alex",
            None,
            "tok-a",
        );
        store.save_session(&tie_zara).unwrap();
        store.save_session(&tie_alex).unwrap();
        {
            let state = store.lock().unwrap();
            state
                .conn
                .execute("UPDATE accounts SET last_used_at = 1700000000", [])
                .unwrap();
            state
                .conn
                .execute("UPDATE servers SET last_used_at = 1700000000", [])
                .unwrap();
        }
        assert_eq!(
            store
                .saved_accounts()
                .unwrap()
                .iter()
                .map(|a| a.username.as_str())
                .collect::<Vec<_>>(),
            vec!["Alex", "Zara"]
        );
        assert_eq!(
            store
                .saved_servers()
                .unwrap()
                .iter()
                .map(|s| s.server_name.as_str())
                .collect::<Vec<_>>(),
            vec!["Alpha Server", "Zeta Server"]
        );

        let state = store.lock().unwrap();
        let mut fk_stmt = state.conn.prepare("PRAGMA foreign_key_check").unwrap();
        let fk_violations: Vec<String> = fk_stmt
            .query_map([], |row| row.get(0))
            .unwrap()
            .collect::<Result<_, _>>()
            .unwrap();
        assert!(fk_violations.is_empty());
    }

    #[test]
    fn remove_account_deletes_home_cache_with_exact_case_sensitive_prefix() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let store = SqliteStore::open(data_dir).unwrap();

        let lower = make_session(
            "srv_1",
            "Home",
            "https://home.example.com",
            "usr_a",
            "alice",
            None,
            "tok-lower",
        );
        let upper = make_session(
            "srv_1",
            "Home",
            "https://home.example.com",
            "USR_A",
            "ALICE",
            None,
            "tok-upper",
        );
        store.save_session(&lower).unwrap();
        store.save_session(&upper).unwrap();

        let feed = sample_home_feed();
        store
            .save_home_cache("srv_1:usr_a:tv:260x480x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srv_1:USR_A:tv:260x480x1280", &feed)
            .unwrap();

        store.remove_account(&lower.account_id).unwrap();
        assert_eq!(
            store.home_cache("srv_1:usr_a:tv:260x480x1280").unwrap(),
            None
        );
        assert_eq!(
            store.home_cache("srv_1:USR_A:tv:260x480x1280").unwrap(),
            Some(feed)
        );
        assert_eq!(store.session().unwrap(), Some(upper));
    }

    #[test]
    fn migrating_v7_db_adds_pin_columns_and_persists_hashed_pins() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES
                     ('device_id', 'v7-dev-id'),
                     ('active_account_id', 'srv-1:usr-1');
                 CREATE TABLE servers (
                     server_id TEXT PRIMARY KEY,
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL
                 );
                 INSERT INTO servers (server_id, server_url, server_name, last_used_at)
                 VALUES ('srv-1', 'https://jellyfin.example.com', 'Home', 1700000100);
                 CREATE TABLE accounts (
                     account_id TEXT PRIMARY KEY,
                     server_id TEXT NOT NULL REFERENCES servers(server_id) ON DELETE CASCADE,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     avatar_url TEXT,
                     access_token TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL,
                     UNIQUE(server_id, user_id)
                 );
                 INSERT INTO accounts (account_id, server_id, user_id, username, avatar_url, access_token, last_used_at)
                 VALUES ('srv-1:usr-1', 'srv-1', 'usr-1', 'alice', NULL, 'secret-tok', 1700000100);
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 PRAGMA user_version = 7;",
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            read_user_version(&store.lock().unwrap().conn),
            migrations::LATEST_VERSION
        );
        assert_eq!(store.session().unwrap(), Some(sample_session()));
        assert!(!store.saved_accounts().unwrap()[0].has_pin);
        assert_eq!(store.account_pin("srv-1:usr-1").unwrap(), None);
        assert!(matches!(
            store.account_pin("srv-1:missing"),
            Err(ButterfinError::InvalidInput { .. })
        ));

        let stored_pin = crate::domain::pin::hash_pin("2580").unwrap();
        store.set_account_pin("srv-1:usr-1", &stored_pin).unwrap();
        assert_eq!(
            store.account_pin("srv-1:usr-1").unwrap(),
            Some(stored_pin.clone())
        );
        assert!(store.session().unwrap().unwrap().has_pin);
        assert!(store.saved_accounts().unwrap()[0].has_pin);
        drop(store);

        {
            let conn = Connection::open(&db_path).unwrap();
            let (raw_hash, raw_salt): (Option<String>, Option<String>) = conn
                .query_row(
                    "SELECT pin_hash, pin_salt FROM accounts WHERE account_id = ?1",
                    params!["srv-1:usr-1"],
                    |row| Ok((row.get(0)?, row.get(1)?)),
                )
                .unwrap();
            let raw_hash = raw_hash.unwrap();
            let raw_salt = raw_salt.unwrap();
            assert_eq!(raw_hash, stored_pin.hash_hex);
            assert_eq!(raw_salt, stored_pin.salt_hex);
            assert_ne!(raw_hash, "2580");
            assert_ne!(raw_salt, "2580");
            assert_eq!(raw_hash.len(), 64);
            assert_eq!(raw_salt.len(), 32);
        }

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert!(reopened.session().unwrap().unwrap().has_pin);
        let reloaded_pin = reopened.account_pin("srv-1:usr-1").unwrap().unwrap();
        assert_eq!(reloaded_pin, stored_pin);
        assert!(crate::domain::pin::verify_pin("2580", &reloaded_pin));
        assert!(!crate::domain::pin::verify_pin("0000", &reloaded_pin));

        reopened.save_session(&sample_session()).unwrap();
        assert!(!reopened.session().unwrap().unwrap().has_pin);
        assert!(!reopened.saved_accounts().unwrap()[0].has_pin);
        assert_eq!(reopened.account_pin("srv-1:usr-1").unwrap(), None);

        reopened
            .set_account_pin("srv-1:usr-1", &stored_pin)
            .unwrap();
        assert!(reopened.session().unwrap().unwrap().has_pin);
        reopened.clear_account_pin("srv-1:usr-1").unwrap();
        assert!(!reopened.session().unwrap().unwrap().has_pin);
        assert_eq!(reopened.account_pin("srv-1:usr-1").unwrap(), None);
        assert!(matches!(
            reopened.set_account_pin("srv-1:missing", &stored_pin),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            reopened.clear_account_pin("srv-1:missing"),
            Err(ButterfinError::InvalidInput { .. })
        ));
    }

    #[test]
    fn in_memory_caches_stay_coherent_across_settings_session_pin_and_removal_mutations() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let store = SqliteStore::open(data_dir).unwrap();

        assert_eq!(store.session().unwrap(), None);
        assert_eq!(store.settings().unwrap(), AppSettings::default());
        assert_eq!(
            store.lock().unwrap().cached_settings,
            Some(AppSettings::default())
        );
        assert_eq!(store.lock().unwrap().cached_session, Some(None));

        let updated_settings = AppSettings {
            accent: AccentPalette::Coral,
            max_bitrate_bps: Some(12_000_000),
            audio_offset_ms: 150,
            time_format: TimeFormatPreference::Hour24,
            date_format: DateFormatPreference::Iso8601,
            ..AppSettings::default()
        };
        store.save_settings(&updated_settings).unwrap();
        assert_eq!(store.settings().unwrap(), updated_settings);
        assert_eq!(
            store.lock().unwrap().cached_settings,
            Some(updated_settings)
        );
        store.save_settings(&updated_settings).unwrap();
        let reopened_settings = SqliteStore::open(data_dir).unwrap().settings().unwrap();
        assert_eq!(reopened_settings, updated_settings);

        let alice = make_session(
            "srv-1",
            "Home",
            "https://home.example.com",
            "usr-1",
            "Alice",
            None,
            "tok-alice",
        );
        let bob = make_session(
            "srv-1",
            "Home",
            "https://home.example.com",
            "usr-2",
            "Bob",
            None,
            "tok-bob",
        );
        let pin = crate::domain::pin::hash_pin("1234").unwrap();

        let mut alice_with_pin_flag = alice.clone();
        alice_with_pin_flag.has_pin = true;
        store.save_session(&alice_with_pin_flag).unwrap();
        assert_eq!(store.session().unwrap(), Some(alice.clone()));
        assert!(
            !store
                .account_session(&alice.account_id)
                .unwrap()
                .unwrap()
                .has_pin
        );

        store.set_account_pin(&alice.account_id, &pin).unwrap();
        assert!(store.session().unwrap().unwrap().has_pin);
        assert!(
            store
                .account_session(&alice.account_id)
                .unwrap()
                .unwrap()
                .has_pin
        );

        store.save_session(&bob).unwrap();
        assert_eq!(store.session().unwrap(), Some(bob.clone()));

        store.clear_account_pin(&alice.account_id).unwrap();
        assert_eq!(store.session().unwrap(), Some(bob.clone()));
        assert!(
            !store
                .account_session(&alice.account_id)
                .unwrap()
                .unwrap()
                .has_pin
        );

        store.set_account_pin(&alice.account_id, &pin).unwrap();
        let switched = store.set_active_account(&alice.account_id).unwrap();
        assert!(switched.has_pin);
        assert!(store.session().unwrap().unwrap().has_pin);

        store.clear_account_pin(&alice.account_id).unwrap();
        assert!(!store.session().unwrap().unwrap().has_pin);

        store.remove_account(&alice.account_id).unwrap();
        assert_eq!(store.session().unwrap(), None);
        assert_eq!(store.lock().unwrap().cached_session, Some(None));

        store.set_active_account(&bob.account_id).unwrap();
        assert_eq!(store.session().unwrap(), Some(bob.clone()));

        let removed = store.remove_server("srv-1").unwrap();
        assert_eq!(removed, vec![bob]);
        assert_eq!(store.session().unwrap(), None);
        assert_eq!(store.lock().unwrap().cached_session, Some(None));
    }

    #[test]
    fn prefix_range_home_cache_delete_uses_index_preserves_siblings_and_bounds_entries() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let store = SqliteStore::open(data_dir).unwrap();

        let usr_1 = make_session(
            "srv-1",
            "Home",
            "https://home.example.com",
            "usr-1",
            "One",
            None,
            "tok-1",
        );
        let usr_10 = make_session(
            "srv-1",
            "Home",
            "https://home.example.com",
            "usr-10",
            "Ten",
            None,
            "tok-10",
        );
        let usr_1a = make_session(
            "srv-1",
            "Home",
            "https://home.example.com",
            "usr-1a",
            "OneA",
            None,
            "tok-1a",
        );
        store.save_session(&usr_1).unwrap();
        store.save_session(&usr_10).unwrap();
        store.save_session(&usr_1a).unwrap();

        let feed = sample_home_feed();
        store
            .save_home_cache("srv-1:usr-1:tv:320x560x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srv-1:usr-1:mobile:300x360x960", &feed)
            .unwrap();
        store
            .save_home_cache("srv-1:usr-10:tv:320x560x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srv-1:usr-1a:tv:320x560x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srv-1:usr-1;tv:320x560x1280", &feed)
            .unwrap();

        {
            let state = store.lock().unwrap();
            let (start, end) = home_cache_prefix_range("srv-1", "usr-1");
            let mut stmt = state
                .conn
                .prepare("EXPLAIN QUERY PLAN DELETE FROM home_cache WHERE cache_key >= ?1 AND cache_key < ?2")
                .unwrap();
            let plan: Vec<String> = stmt
                .query_map(params![start, end], |row| row.get::<_, String>(3))
                .unwrap()
                .collect::<Result<_, _>>()
                .unwrap();
            assert!(
                plan.iter()
                    .any(|detail| detail.contains("SEARCH home_cache USING")),
                "expected indexed range scan plan, got: {plan:?}"
            );
        }

        store.remove_account(&usr_1.account_id).unwrap();
        assert_eq!(
            store.home_cache("srv-1:usr-1:tv:320x560x1280").unwrap(),
            None
        );
        assert_eq!(
            store.home_cache("srv-1:usr-1:mobile:300x360x960").unwrap(),
            None
        );
        assert_eq!(
            store.home_cache("srv-1:usr-10:tv:320x560x1280").unwrap(),
            Some(feed.clone())
        );
        assert_eq!(
            store.home_cache("srv-1:usr-1a:tv:320x560x1280").unwrap(),
            Some(feed.clone())
        );
        assert_eq!(
            store.home_cache("srv-1:usr-1;tv:320x560x1280").unwrap(),
            Some(feed.clone())
        );

        for idx in 0..(MAX_HOME_CACHE_ENTRIES as usize + 3) {
            store
                .save_home_cache(&format!("cap-srv:usr-{idx:02}:tv"), &feed)
                .unwrap();
        }
        store.save_home_cache("cap-srv:usr-03:tv", &feed).unwrap();
        store.save_home_cache("cap-srv:usr-last:tv", &feed).unwrap();

        let count: i64 = store
            .lock()
            .unwrap()
            .conn
            .query_row("SELECT COUNT(*) FROM home_cache", [], |row| row.get(0))
            .unwrap();
        assert_eq!(count, MAX_HOME_CACHE_ENTRIES);
        assert_eq!(store.home_cache("cap-srv:usr-00:tv").unwrap(), None);
        assert_eq!(
            store.home_cache("cap-srv:usr-03:tv").unwrap(),
            Some(feed.clone())
        );
        assert_eq!(store.home_cache("cap-srv:usr-last:tv").unwrap(), Some(feed));
    }

    #[test]
    fn migrating_v9_db_backfills_local_and_remote_urls_preserving_accounts_pins_and_caches() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");
        let saved_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::ReleaseDate,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters::default(),
        };
        let prefs_json = serde_json::to_string(&saved_prefs).unwrap();
        let feed = sample_home_feed();
        let feed_json = serde_json::to_string(&feed).unwrap();
        let stored_pin = crate::domain::pin::hash_pin("2468").unwrap();

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES
                     ('device_id', 'v9-dev-id'),
                     ('active_account_id', 'srv-lan:usr-1');
                 CREATE TABLE servers (
                     server_id TEXT PRIMARY KEY,
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL
                 );
                 INSERT INTO servers (server_id, server_url, server_name, last_used_at)
                 VALUES
                     ('srv-lan', 'HTTP://192.168.1.50:8096/', 'Home LAN', 200),
                     ('srv-pub', 'HTTPS://Jellyfin.Example.COM/Jellyfin/', 'Public', 100);
                 CREATE TABLE accounts (
                     account_id TEXT PRIMARY KEY,
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     avatar_url TEXT,
                     access_token TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL,
                     pin_hash TEXT,
                     pin_salt TEXT
                 );
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 PRAGMA user_version = 9;",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO accounts
                     (account_id, server_id, user_id, username, avatar_url, access_token, last_used_at, pin_hash, pin_salt)
                 VALUES
                     ('srv-lan:usr-1', 'srv-lan', 'usr-1', 'alice', 'http://192.168.1.50:8096/Users/usr-1/Images/Primary?tag=a1', 'tok-1', 200, ?1, ?2)",
                params![stored_pin.hash_hex, stored_pin.salt_hex],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO home_cache (cache_key, payload_json, updated_at) VALUES (?1, ?2, ?3)",
                params!["srv-lan:usr-1:tv:320x560x1280", feed_json, 200_i64],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES (?1, ?2, ?3, ?4)",
                params!["srv-lan", "usr-1", "lib-mov", prefs_json],
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            read_user_version(&store.lock().unwrap().conn),
            migrations::LATEST_VERSION
        );
        assert_eq!(store.device_id().unwrap(), "v9-dev-id");

        let servers = store.saved_servers().unwrap();
        assert_eq!(
            servers,
            vec![
                SavedServer {
                    server_id: "srv-lan".into(),
                    server_name: "Home LAN".into(),
                    server_url: "http://192.168.1.50:8096".into(),
                    local_url: Some("http://192.168.1.50:8096".into()),
                    remote_url: None,
                    active_endpoint_kind: crate::domain::ServerEndpointKind::Local,
                },
                SavedServer {
                    server_id: "srv-pub".into(),
                    server_name: "Public".into(),
                    server_url: "https://jellyfin.example.com/Jellyfin".into(),
                    local_url: None,
                    remote_url: Some("https://jellyfin.example.com/Jellyfin".into()),
                    active_endpoint_kind: crate::domain::ServerEndpointKind::Remote,
                },
            ]
        );

        let session = store.session().unwrap().unwrap();
        assert_eq!(session.server_url.as_str(), "http://192.168.1.50:8096");
        assert_eq!(
            session.local_url.as_ref().map(ServerUrl::as_str),
            Some("http://192.168.1.50:8096")
        );
        assert_eq!(session.remote_url, None);
        assert_eq!(
            session.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Local
        );
        assert!(session.has_pin);
        assert_eq!(
            store.account_pin("srv-lan:usr-1").unwrap(),
            Some(stored_pin)
        );
        assert_eq!(
            store.home_cache("srv-lan:usr-1:tv:320x560x1280").unwrap(),
            Some(feed)
        );
        assert_eq!(
            store
                .library_view_preferences("srv-lan", "usr-1")
                .unwrap()
                .get("lib-mov"),
            Some(&saved_prefs)
        );
    }

    #[test]
    fn endpoint_updates_and_switches_keep_cached_session_and_cached_urls_coherent() {
        let tmp = tempfile::tempdir().unwrap();
        let store = SqliteStore::open(tmp.path().to_str().unwrap()).unwrap();

        let local = ServerUrl::parse("http://192.168.1.50:8096").unwrap();
        let remote = ServerUrl::parse("https://jellyfin.example.com").unwrap();
        let alice = make_session(
            "srv-1",
            "Home",
            local.as_str(),
            "usr-1",
            "alice",
            Some("http://192.168.1.50:8096/Users/usr-1/Images/Primary?tag=a1"),
            "tok-a",
        );
        store.save_session(&alice).unwrap();

        let mut feed = sample_home_feed();
        feed.rails[0].items[0].image_url =
            Some("http://192.168.1.50:8096/Items/item-1/Images/Primary".into());
        feed.rails[0].items[0].backdrop_url =
            Some("http://192.168.1.50:8096/Items/item-1/Images/Backdrop".into());
        store
            .save_home_cache("srv-1:usr-1:tv:320x560x1280", &feed)
            .unwrap();

        let warmed = store.session().unwrap().unwrap();
        assert_eq!(warmed.server_url, local);
        assert_eq!(
            warmed.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Local
        );

        let updated_server = store
            .update_server_endpoints("srv-1", Some(&local), Some(&remote), &remote)
            .unwrap();
        assert_eq!(updated_server.server_url, remote.as_str());
        assert_eq!(
            updated_server.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Remote
        );

        let after_update = store.session().unwrap().unwrap();
        assert_eq!(after_update.server_url, remote);
        assert_eq!(after_update.local_url.as_ref(), Some(&local));
        assert_eq!(after_update.remote_url.as_ref(), Some(&remote));
        assert_eq!(
            after_update.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Remote
        );
        assert_eq!(
            after_update.avatar_url.as_deref(),
            Some("https://jellyfin.example.com/Users/usr-1/Images/Primary?tag=a1")
        );

        let rewritten_feed = store
            .home_cache("srv-1:usr-1:tv:320x560x1280")
            .unwrap()
            .unwrap();
        assert_eq!(
            rewritten_feed.rails[0].items[0].image_url.as_deref(),
            Some("https://jellyfin.example.com/Items/item-1/Images/Primary")
        );
        assert_eq!(
            rewritten_feed.rails[0].items[0].backdrop_url.as_deref(),
            Some("https://jellyfin.example.com/Items/item-1/Images/Backdrop")
        );

        let switched = store
            .set_active_server_url("srv-1", &local)
            .unwrap()
            .unwrap();
        assert_eq!(switched.server_url, local);
        assert_eq!(
            switched.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Local
        );
        assert_eq!(
            switched.avatar_url.as_deref(),
            Some("http://192.168.1.50:8096/Users/usr-1/Images/Primary?tag=a1")
        );
        assert_eq!(store.session().unwrap(), Some(switched));

        let unconfigured = ServerUrl::parse("https://stale.example.com").unwrap();
        let unchanged = store
            .set_active_server_url("srv-1", &unconfigured)
            .unwrap()
            .unwrap();
        assert_eq!(unchanged.server_url, local);

        let bob = make_session(
            "srv-1",
            "Home",
            remote.as_str(),
            "usr-2",
            "bob",
            Some("https://jellyfin.example.com/Users/usr-2/Images/Primary?tag=b1"),
            "tok-b",
        );
        store.save_session(&bob).unwrap();
        let bob_session = store.session().unwrap().unwrap();
        assert_eq!(bob_session.server_url, remote);
        assert_eq!(bob_session.local_url.as_ref(), Some(&local));
        assert_eq!(bob_session.remote_url.as_ref(), Some(&remote));
        assert_eq!(
            bob_session.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Remote
        );
        assert_eq!(store.saved_servers().unwrap().len(), 1);
    }

    #[test]
    fn reauth_preserves_split_dns_and_vpn_dual_endpoints_without_wiping_alternate() {
        let tmp = tempfile::tempdir().unwrap();
        let store = SqliteStore::open(tmp.path().to_str().unwrap()).unwrap();

        let split_local = ServerUrl::parse("https://lan.example.com").unwrap();
        let split_remote = ServerUrl::parse("https://public.example.com").unwrap();
        let alice_split = make_session(
            "srv-split",
            "Split DNS",
            split_local.as_str(),
            "usr-1",
            "alice",
            None,
            "tok-1",
        );
        store.save_session(&alice_split).unwrap();
        store
            .update_server_endpoints(
                "srv-split",
                Some(&split_local),
                Some(&split_remote),
                &split_local,
            )
            .unwrap();

        let bob_split = make_session(
            "srv-split",
            "Split DNS",
            split_local.as_str(),
            "usr-2",
            "bob",
            None,
            "tok-2",
        );
        store.save_session(&bob_split).unwrap();
        let split_after = store.session().unwrap().unwrap();
        assert_eq!(split_after.server_url, split_local);
        assert_eq!(split_after.local_url.as_ref(), Some(&split_local));
        assert_eq!(split_after.remote_url.as_ref(), Some(&split_remote));
        assert_eq!(
            split_after.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Local
        );

        let vpn_local = ServerUrl::parse("http://192.168.1.50:8096").unwrap();
        let vpn_remote = ServerUrl::parse("http://10.8.0.5:8096").unwrap();
        let alice_vpn = make_session(
            "srv-vpn",
            "Home VPN",
            vpn_local.as_str(),
            "usr-1",
            "alice",
            None,
            "tok-3",
        );
        store.save_session(&alice_vpn).unwrap();
        store
            .update_server_endpoints("srv-vpn", Some(&vpn_local), Some(&vpn_remote), &vpn_remote)
            .unwrap();

        let bob_vpn = make_session(
            "srv-vpn",
            "Home VPN",
            vpn_remote.as_str(),
            "usr-2",
            "bob",
            None,
            "tok-4",
        );
        store.save_session(&bob_vpn).unwrap();
        let vpn_after = store.session().unwrap().unwrap();
        assert_eq!(vpn_after.server_url, vpn_remote);
        assert_eq!(vpn_after.local_url.as_ref(), Some(&vpn_local));
        assert_eq!(vpn_after.remote_url.as_ref(), Some(&vpn_remote));
        assert_eq!(
            vpn_after.active_endpoint_kind,
            crate::domain::ServerEndpointKind::Remote
        );
    }

    #[test]
    fn migrating_v10_db_adds_series_track_preferences_preserving_existing_state_and_cascades() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");
        let saved_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::CommunityRating,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters::default(),
        };
        let prefs_json = serde_json::to_string(&saved_prefs).unwrap();
        let feed = sample_home_feed();
        let feed_json = serde_json::to_string(&feed).unwrap();
        let stored_pin = crate::domain::pin::hash_pin("3579").unwrap();

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "PRAGMA foreign_keys = ON;
                 CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES
                     ('device_id', 'v10-dev-id'),
                     ('active_account_id', 'srv-1:usr-1');
                 CREATE TABLE servers (
                     server_id TEXT PRIMARY KEY,
                     server_url TEXT NOT NULL,
                     local_url TEXT,
                     remote_url TEXT,
                     server_name TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL
                 );
                 INSERT INTO servers (server_id, server_url, local_url, remote_url, server_name, last_used_at)
                 VALUES
                     ('srv-1', 'http://192.168.1.50:8096', 'http://192.168.1.50:8096', 'https://jellyfin.example.com', 'Home', 300),
                     ('srv-2', 'https://other.example.com', NULL, 'https://other.example.com', 'Other', 200);
                 CREATE TABLE accounts (
                     account_id TEXT PRIMARY KEY,
                     server_id TEXT NOT NULL REFERENCES servers(server_id) ON DELETE CASCADE,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     avatar_url TEXT,
                     access_token TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL,
                     pin_hash TEXT,
                     pin_salt TEXT,
                     UNIQUE(server_id, user_id)
                 );
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 PRAGMA user_version = 10;",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO accounts
                     (account_id, server_id, user_id, username, avatar_url, access_token, last_used_at, pin_hash, pin_salt)
                 VALUES
                     ('srv-1:usr-1', 'srv-1', 'usr-1', 'alice', NULL, 'tok-1', 300, ?1, ?2),
                     ('srv-1:usr-2', 'srv-1', 'usr-2', 'bob', NULL, 'tok-2', 250, NULL, NULL),
                     ('srv-2:usr-3', 'srv-2', 'usr-3', 'carol', NULL, 'tok-3', 200, NULL, NULL)",
                params![stored_pin.hash_hex, stored_pin.salt_hex],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO home_cache (cache_key, payload_json, updated_at) VALUES (?1, ?2, ?3)",
                params!["srv-1:usr-1:tv:320x560x1280", feed_json, 300_i64],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES (?1, ?2, ?3, ?4)",
                params!["srv-1", "usr-1", "lib-tv", prefs_json],
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            read_user_version(&store.lock().unwrap().conn),
            migrations::LATEST_VERSION
        );
        assert_eq!(store.device_id().unwrap(), "v10-dev-id");
        let session = store.session().unwrap().unwrap();
        assert_eq!(session.account_id, "srv-1:usr-1");
        assert_eq!(
            session.local_url.as_ref().map(ServerUrl::as_str),
            Some("http://192.168.1.50:8096")
        );
        assert_eq!(
            session.remote_url.as_ref().map(ServerUrl::as_str),
            Some("https://jellyfin.example.com")
        );
        assert!(session.has_pin);
        assert_eq!(store.account_pin("srv-1:usr-1").unwrap(), Some(stored_pin));
        assert_eq!(
            store.home_cache("srv-1:usr-1:tv:320x560x1280").unwrap(),
            Some(feed)
        );
        assert_eq!(
            store
                .library_view_preferences("srv-1", "usr-1")
                .unwrap()
                .get("lib-tv"),
            Some(&saved_prefs)
        );

        assert_eq!(
            store
                .series_track_preference("srv-1:usr-1", "ser-1")
                .unwrap(),
            None
        );

        let anime_pref = SeriesTrackPreference {
            audio_language: Some(" JPN ".into()),
            subtitle: SeriesSubtitlePreference::Track {
                language: "ENG".into(),
                forced: false,
            },
        };
        store
            .save_series_track_preference("srv-1:usr-1", "ser-1", &anime_pref)
            .unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-1", "ser-1")
                .unwrap(),
            Some(SeriesTrackPreference {
                audio_language: Some("ja".into()),
                subtitle: SeriesSubtitlePreference::Track {
                    language: "en".into(),
                    forced: false,
                },
            })
        );
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-2", "ser-1")
                .unwrap(),
            None
        );

        let off_pref = SeriesTrackPreference {
            audio_language: None,
            subtitle: SeriesSubtitlePreference::Off,
        };
        store
            .save_series_track_preference("srv-1:usr-2", "ser-1", &off_pref)
            .unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-2", "ser-1")
                .unwrap(),
            Some(off_pref.clone())
        );

        let forced_pref = SeriesTrackPreference {
            audio_language: Some("deu".into()),
            subtitle: SeriesSubtitlePreference::Track {
                language: "fre".into(),
                forced: true,
            },
        };
        store
            .save_series_track_preference("srv-2:usr-3", "ser-2", &forced_pref)
            .unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-2:usr-3", "ser-2")
                .unwrap(),
            Some(SeriesTrackPreference {
                audio_language: Some("de".into()),
                subtitle: SeriesSubtitlePreference::Track {
                    language: "fr".into(),
                    forced: true,
                },
            })
        );

        store
            .save_series_track_preference(
                "srv-1:usr-1",
                "ser-empty",
                &SeriesTrackPreference::default(),
            )
            .unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-1", "ser-empty")
                .unwrap(),
            None
        );

        store
            .save_series_track_preference("srv-1:usr-1", "ser-1", &SeriesTrackPreference::default())
            .unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-1", "ser-1")
                .unwrap(),
            None
        );

        store
            .save_series_track_preference("srv-1:usr-1", "ser-1", &anime_pref)
            .unwrap();
        store
            .clear_series_track_preference("srv-1:usr-1", "ser-1")
            .unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-1", "ser-1")
                .unwrap(),
            None
        );

        store
            .save_series_track_preference("srv-1:usr-1", "ser-1", &anime_pref)
            .unwrap();
        store.remove_account("srv-1:usr-1").unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-1", "ser-1")
                .unwrap(),
            None
        );
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-2", "ser-1")
                .unwrap(),
            Some(off_pref)
        );
        assert!(
            store
                .series_track_preference("srv-2:usr-3", "ser-2")
                .unwrap()
                .is_some()
        );

        store.remove_server("srv-1").unwrap();
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-2", "ser-1")
                .unwrap(),
            None
        );
        assert!(
            !store
                .has_any_series_track_preferences("srv-1:usr-2")
                .unwrap()
        );
        assert!(
            store
                .has_any_series_track_preferences("srv-2:usr-3")
                .unwrap()
        );
        assert!(
            store
                .series_track_preference("srv-2:usr-3", "ser-2")
                .unwrap()
                .is_some()
        );
    }

    #[test]
    fn corrupt_series_track_preference_rows_degrade_gracefully_to_unset_or_none() {
        let dir = tempfile::tempdir().unwrap();
        let store = SqliteStore::open(dir.path().to_str().unwrap()).unwrap();
        let session = sample_session();
        store.save_session(&session).unwrap();
        assert!(
            !store
                .has_any_series_track_preferences(&session.account_id)
                .unwrap()
        );

        {
            let state = store.lock().unwrap();
            state
                .conn
                .execute_batch(
                    "INSERT INTO series_track_preferences
                        (account_id, series_id, audio_language, subtitle_mode, subtitle_language, subtitle_forced, updated_at)
                     VALUES
                        ('srv-1:usr-1', 'ser-garbage-with-audio', 'JPN', 'garbage', 'eng', 1, 100),
                        ('srv-1:usr-1', 'ser-garbage-only', NULL, 'garbage', 'eng', 0, 100),
                        ('srv-1:usr-1', 'ser-track-null-lang', NULL, 'track', NULL, 1, 100),
                        ('srv-1:usr-1', 'ser-track-und-lang', 'ENG', 'track', 'und', 0, 100);",
                )
                .unwrap();
        }

        assert!(
            store
                .has_any_series_track_preferences(&session.account_id)
                .unwrap()
        );
        assert_eq!(
            store
                .series_track_preference(&session.account_id, "ser-garbage-with-audio")
                .unwrap(),
            Some(SeriesTrackPreference {
                audio_language: Some("ja".into()),
                subtitle: SeriesSubtitlePreference::Unset,
            })
        );
        assert_eq!(
            store
                .series_track_preference(&session.account_id, "ser-garbage-only")
                .unwrap(),
            None
        );
        assert_eq!(
            store
                .series_track_preference(&session.account_id, "ser-track-null-lang")
                .unwrap(),
            None
        );
        assert_eq!(
            store
                .series_track_preference(&session.account_id, "ser-track-und-lang")
                .unwrap(),
            Some(SeriesTrackPreference {
                audio_language: Some("en".into()),
                subtitle: SeriesSubtitlePreference::Unset,
            })
        );
    }

    #[test]
    fn migrates_v11_to_v12_and_persists_cascades_and_recovers_corrupt_home_layout() {
        use crate::domain::pin::hash_pin;
        use crate::domain::{HomeSectionConfig, HomeSectionId};

        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");
        let stored_pin = hash_pin("2468").unwrap();
        let seeded_prefs = LibraryViewPreferences {
            sort_by: LibrarySortBy::DateAdded,
            sort_order: crate::domain::SortOrder::Descending,
            filters: crate::domain::LibraryFilters::default(),
        };
        let seeded_prefs_json = serde_json::to_string(&seeded_prefs).unwrap();

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.pragma_update(None, "foreign_keys", "ON").unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (
                     key TEXT PRIMARY KEY,
                     value TEXT NOT NULL
                 );
                 CREATE TABLE servers (
                     server_id TEXT PRIMARY KEY,
                     server_url TEXT NOT NULL,
                     server_name TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL,
                     local_url TEXT,
                     remote_url TEXT
                 );
                 CREATE TABLE accounts (
                     account_id TEXT PRIMARY KEY,
                     server_id TEXT NOT NULL REFERENCES servers(server_id) ON DELETE CASCADE,
                     user_id TEXT NOT NULL,
                     username TEXT NOT NULL,
                     avatar_url TEXT,
                     access_token TEXT NOT NULL,
                     last_used_at INTEGER NOT NULL,
                     pin_hash TEXT,
                     pin_salt TEXT,
                     UNIQUE(server_id, user_id)
                 );
                 CREATE TABLE home_cache (
                     cache_key TEXT PRIMARY KEY,
                     payload_json TEXT NOT NULL,
                     updated_at INTEGER NOT NULL
                 );
                 CREATE TABLE library_view_preferences (
                     server_id TEXT NOT NULL,
                     user_id TEXT NOT NULL,
                     library_id TEXT NOT NULL,
                     payload_json TEXT NOT NULL,
                     PRIMARY KEY (server_id, user_id, library_id)
                 );
                 CREATE TABLE series_track_preferences (
                     account_id TEXT NOT NULL REFERENCES accounts(account_id) ON DELETE CASCADE,
                     series_id TEXT NOT NULL,
                     audio_language TEXT,
                     subtitle_mode TEXT NOT NULL DEFAULT 'none',
                     subtitle_language TEXT,
                     subtitle_forced INTEGER NOT NULL DEFAULT 0,
                     updated_at INTEGER NOT NULL,
                     PRIMARY KEY (account_id, series_id)
                 );
                 INSERT INTO servers (server_id, server_url, server_name, last_used_at, local_url, remote_url)
                 VALUES
                     ('srv-1', 'http://192.168.1.50:8096', 'Home', 200, 'http://192.168.1.50:8096', 'https://home.example.com'),
                     ('srv-2', 'https://remote.example.com', 'Remote', 100, NULL, 'https://remote.example.com');
                 INSERT INTO meta (key, value) VALUES ('active_account_id', 'srv-1:usr-1');
                 PRAGMA user_version = 11;",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO accounts
                     (account_id, server_id, user_id, username, avatar_url, access_token, last_used_at, pin_hash, pin_salt)
                 VALUES
                     ('srv-1:usr-1', 'srv-1', 'usr-1', 'alice', NULL, 'tok-a', 200, ?1, ?2),
                     ('srv-1:usr-2', 'srv-1', 'usr-2', 'bob', NULL, 'tok-b', 150, NULL, NULL),
                     ('srv-1:usr-10', 'srv-1', 'usr-10', 'diana', NULL, 'tok-d', 120, NULL, NULL),
                     ('srv-2:usr-3', 'srv-2', 'usr-3', 'carol', NULL, 'tok-c', 100, NULL, NULL)",
                params![stored_pin.hash_hex, stored_pin.salt_hex],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
                 VALUES ('srv-1', 'usr-1', 'lib-1', ?1)",
                params![seeded_prefs_json],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO series_track_preferences
                     (account_id, series_id, audio_language, subtitle_mode, subtitle_language, subtitle_forced, updated_at)
                 VALUES ('srv-1:usr-1', 'ser-1', 'ja', 'track', 'en', 0, 200)",
                [],
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(store.home_layout_preferences("srv-1:usr-1").unwrap(), None);
        assert_eq!(
            store
                .series_track_preference("srv-1:usr-1", "ser-1")
                .unwrap(),
            Some(SeriesTrackPreference {
                audio_language: Some("ja".into()),
                subtitle: SeriesSubtitlePreference::Track {
                    language: "en".into(),
                    forced: false,
                },
            })
        );

        let srv1 = store.saved_server("srv-1").unwrap().unwrap();
        assert_eq!(srv1.local_url.as_deref(), Some("http://192.168.1.50:8096"));
        assert_eq!(srv1.remote_url.as_deref(), Some("https://home.example.com"));
        let active = store.session().unwrap().unwrap();
        assert_eq!(active.account_id, "srv-1:usr-1");
        assert!(active.has_pin);
        assert_eq!(store.account_pin("srv-1:usr-1").unwrap(), Some(stored_pin));
        assert_eq!(
            store
                .library_view_preferences("srv-1", "usr-1")
                .unwrap()
                .get("lib-1"),
            Some(&seeded_prefs)
        );

        let feed = sample_home_feed();
        store
            .save_home_cache("srv-1:usr-1:tv:320x560x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srv-1:usr-10:tv:320x560x1280", &feed)
            .unwrap();
        store
            .save_home_cache("srv-1:usr-2:tv:320x560x1280", &feed)
            .unwrap();

        let alice_prefs = HomeLayoutPreferences {
            sections: vec![
                HomeSectionConfig {
                    id: HomeSectionId::Favorites,
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::ContinueWatching,
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-1".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::Collections,
                    visible: false,
                },
            ],
        };
        store
            .save_home_layout_preferences("srv-1:usr-1", &alice_prefs)
            .unwrap();
        assert_eq!(
            store.home_layout_preferences("srv-1:usr-1").unwrap(),
            Some(alice_prefs.clone())
        );
        assert_eq!(
            store.home_cache("srv-1:usr-1:tv:320x560x1280").unwrap(),
            None
        );
        assert!(
            store
                .home_cache("srv-1:usr-10:tv:320x560x1280")
                .unwrap()
                .is_some()
        );
        assert!(
            store
                .home_cache("srv-1:usr-2:tv:320x560x1280")
                .unwrap()
                .is_some()
        );

        assert!(
            !store
                .save_home_cache_if_current(
                    &active,
                    &HomeLayoutPreferences::default(),
                    "srv-1:usr-1:tv:320x560x1280",
                    &feed,
                )
                .unwrap()
        );
        assert_eq!(
            store.home_cache("srv-1:usr-1:tv:320x560x1280").unwrap(),
            None
        );

        let mut stale_token_session = active.clone();
        stale_token_session.access_token = "tok-old".into();
        assert!(
            !store
                .save_home_cache_if_current(
                    &stale_token_session,
                    &alice_prefs,
                    "srv-1:usr-1:tv:320x560x1280",
                    &feed,
                )
                .unwrap()
        );
        assert_eq!(
            store.home_cache("srv-1:usr-1:tv:320x560x1280").unwrap(),
            None
        );

        assert!(
            store
                .save_home_cache_if_current(
                    &active,
                    &alice_prefs,
                    "srv-1:usr-1:tv:320x560x1280",
                    &feed,
                )
                .unwrap()
        );
        assert_eq!(
            store.home_cache("srv-1:usr-1:tv:320x560x1280").unwrap(),
            Some(feed.clone())
        );

        let bob_prefs = HomeLayoutPreferences {
            sections: vec![HomeSectionConfig {
                id: HomeSectionId::Collections,
                visible: true,
            }],
        };
        store
            .save_home_layout_preferences("srv-1:usr-2", &bob_prefs)
            .unwrap();
        store
            .save_home_layout_preferences("srv-2:usr-3", &bob_prefs)
            .unwrap();

        assert!(matches!(
            store.save_home_layout_preferences("srv-missing:usr-9", &alice_prefs),
            Err(ButterfinError::InvalidInput { .. })
        ));

        store
            .save_home_cache("srv-1:usr-1:mobile:300x360x960", &feed)
            .unwrap();
        store.clear_home_layout_preferences("srv-1:usr-1").unwrap();
        assert_eq!(store.home_layout_preferences("srv-1:usr-1").unwrap(), None);
        assert_eq!(
            store.home_cache("srv-1:usr-1:mobile:300x360x960").unwrap(),
            None
        );
        assert!(
            store
                .home_cache("srv-1:usr-10:tv:320x560x1280")
                .unwrap()
                .is_some()
        );

        store
            .save_home_layout_preferences("srv-1:usr-1", &alice_prefs)
            .unwrap();
        {
            let state = store.lock().unwrap();
            state
                .conn
                .execute(
                    "UPDATE home_layout_preferences SET layout_json = '{not-valid-json' WHERE account_id = 'srv-1:usr-1'",
                    [],
                )
                .unwrap();
        }
        assert_eq!(store.home_layout_preferences("srv-1:usr-1").unwrap(), None);

        store.remove_account("srv-1:usr-2").unwrap();
        assert_eq!(store.home_layout_preferences("srv-1:usr-2").unwrap(), None);
        {
            let state = store.lock().unwrap();
            let remaining: i64 = state
                .conn
                .query_row(
                    "SELECT COUNT(*) FROM home_layout_preferences WHERE account_id = 'srv-1:usr-2'",
                    [],
                    |row| row.get(0),
                )
                .unwrap();
            assert_eq!(remaining, 0);
        }

        store.remove_server("srv-2").unwrap();
        {
            let state = store.lock().unwrap();
            let remaining: i64 = state
                .conn
                .query_row(
                    "SELECT COUNT(*) FROM home_layout_preferences WHERE account_id = 'srv-2:usr-3'",
                    [],
                    |row| row.get(0),
                )
                .unwrap();
            assert_eq!(remaining, 0);
        }
    }

    #[test]
    fn home_cache_loads_legacy_latest_rail_json_without_library_id() {
        let tmp = tempfile::tempdir().unwrap();
        let store = SqliteStore::open(tmp.path().to_str().unwrap()).unwrap();
        let legacy_json = r#"{
            "libraries":[{"id":"lib-mov","name":"Movies","kind":"Movies"}],
            "rails":[{"id":"latest-lib-mov","kind":{"Latest":{"library_name":"Movies"}},"items":[{"id":"mov-1","title":"Dune","subtitle":null,"metadata":{"year":2021,"runtime_minutes":155,"community_rating":8.0,"official_rating":"PG-13"},"overview":null,"badge":null,"kind":"Movie","aspect":"Poster","click_action":"Play","series_id":null,"series_name":null,"image_url":null,"backdrop_url":null,"progress_fraction":null,"can_resume":false,"is_played":false,"is_favorite":false}]}]
        }"#;
        {
            let state = store.lock().unwrap();
            state
                .conn
                .execute(
                    "INSERT INTO home_cache (cache_key, payload_json, updated_at) VALUES (?1, ?2, 1)",
                    rusqlite::params!["srv-1:usr-1:mobile", legacy_json],
                )
                .unwrap();
        }

        let loaded = store.home_cache("srv-1:usr-1:mobile").unwrap().unwrap();
        assert_eq!(
            loaded.rails[0].kind,
            RailKind::Latest {
                library_id: String::new(),
                library_name: "Movies".into(),
            }
        );
        assert_eq!(loaded.rails[0].items[0].metadata.critic_rating, None);
    }

    fn sample_stored_download(
        id: &str,
        account_id: &str,
        item_id: &str,
        series_id: Option<&str>,
    ) -> StoredDownload {
        StoredDownload {
            download_id: id.into(),
            account_id: account_id.into(),
            item_id: item_id.into(),
            media_source_id: format!("src-{item_id}"),
            media_kind: if series_id.is_some() {
                MediaKind::Episode
            } else {
                MediaKind::Movie
            },
            series_id: series_id.map(str::to_owned),
            series_name: series_id.map(|_| "Andor".into()),
            season_id: series_id.map(|_| "season-1".into()),
            season_number: series_id.map(|_| 1),
            episode_number: series_id.map(|_| 2),
            title: format!("Title {item_id}"),
            quality: DownloadQuality::Balanced720p,
            audio_stream_index: Some(1),
            burn_in_subtitle_index: Some(4),
            status: DownloadStatus::Queued,
            failure_reason: None,
            bytes_downloaded: 0,
            estimated_total_bytes: Some(1_500_000_000),
            etag: None,
            media_rel_path: None,
            has_poster: false,
            snapshot: OfflineItemSnapshot {
                subtitle: if series_id.is_some() {
                    Some(ItemSubtitle::Episode {
                        season_number: Some(1),
                        episode_number: Some(2),
                        episode_title: Some("That Would Be Me".into()),
                    })
                } else {
                    Some(ItemSubtitle::Year { year: 2021 })
                },
                duration_ms: Some(2_700_000),
                ..OfflineItemSnapshot::default()
            },
            resume_position_ms: 0,
            is_played: false,
            created_at_ms: 1_000,
            updated_at_ms: 1_000,
        }
    }

    fn sample_pending_report(
        account_id: &str,
        item_id: &str,
        position_ms: u64,
        is_played: bool,
        recorded_at_ms: i64,
    ) -> PendingPlaybackReport {
        PendingPlaybackReport {
            account_id: account_id.into(),
            item_id: item_id.into(),
            position_ms,
            is_played,
            recorded_at_ms,
            revision: 0,
        }
    }

    #[test]
    fn downloads_lifecycle_revision_cas_reconcile_and_cascade() {
        let tmp = tempfile::tempdir().unwrap();
        let store = SqliteStore::open(tmp.path().to_str().unwrap()).unwrap();

        let s1_u1 = make_session(
            "srv-1",
            "Home",
            "https://home.local",
            "usr-1",
            "Alice",
            None,
            "tok-1",
        );
        let s1_u2 = make_session(
            "srv-1",
            "Home",
            "https://home.local",
            "usr-2",
            "Bob",
            None,
            "tok-2",
        );
        let s2_u3 = make_session(
            "srv-2",
            "Cabin",
            "https://cabin.local",
            "usr-3",
            "Cara",
            None,
            "tok-3",
        );
        for s in [&s1_u1, &s1_u2, &s2_u3] {
            store.save_session(s).unwrap();
        }

        let a1 = &s1_u1.account_id;
        let a2 = &s1_u2.account_id;
        let a3 = &s2_u3.account_id;
        let d1 = sample_stored_download("dl-1", a1, "mov-1", None);
        let d2 = sample_stored_download("dl-2", a2, "ep-1", Some("ser-1"));
        let d3 = sample_stored_download("dl-3", a3, "mov-9", None);
        assert!(
            store
                .upsert_downloads(&[d1.clone(), d2, d3])
                .unwrap()
                .is_empty()
        );

        let d1b = sample_stored_download("dl-1b", a1, "mov-1", None);
        assert_eq!(
            store.upsert_downloads(std::slice::from_ref(&d1b)).unwrap(),
            vec!["dl-1"]
        );
        assert!(
            store
                .upsert_downloads(std::slice::from_ref(&d1b))
                .unwrap()
                .is_empty()
        );
        assert_eq!(store.download_by_id("dl-1b").unwrap(), Some(d1b));
        assert_eq!(
            store.next_queued_download_id(a1).unwrap(),
            Some("dl-1b".into())
        );
        let summaries = store.download_summaries_for_account(a1).unwrap();
        assert_eq!(summaries.len(), 1);
        assert_eq!(
            summaries[0].subtitle,
            Some(ItemSubtitle::Year { year: 2021 })
        );

        let set_st = |from, to, r| store.update_download_status("dl-1b", from, to, r).unwrap();
        let set_prog = |bytes| {
            store
                .update_download_transfer_progress(
                    "dl-1b",
                    &DownloadTransferProgress {
                        bytes_downloaded: bytes,
                        estimated_total_bytes: Some(1_500_000_000),
                        etag: Some("\"v1\"".into()),
                    },
                )
                .unwrap()
        };
        assert!(set_st(
            DownloadStatus::Queued,
            DownloadStatus::Downloading,
            None
        ));
        assert!(!set_st(
            DownloadStatus::Queued,
            DownloadStatus::Downloading,
            None
        ));
        assert!(set_prog(500_000));
        assert_eq!(
            store
                .reset_stale_downloading_to_queued(&["dl-1b".into()])
                .unwrap(),
            0
        );
        assert_eq!(store.reset_stale_downloading_to_queued(&[]).unwrap(), 1);
        assert_eq!(
            store.download_by_id("dl-1b").unwrap().unwrap().status,
            DownloadStatus::Queued
        );

        assert!(set_st(
            DownloadStatus::Queued,
            DownloadStatus::Paused,
            Some(DownloadFailureReason::Network)
        ));
        assert_eq!(
            store
                .download_by_id("dl-1b")
                .unwrap()
                .unwrap()
                .failure_reason,
            None
        );
        assert!(set_prog(510_000));
        assert!(
            !store
                .mark_download_completed(
                    "dl-1b",
                    "src-new",
                    1_400_000_000,
                    "hls/playlist.m3u8",
                    true,
                    &d1.snapshot
                )
                .unwrap()
        );

        assert_eq!(store.set_account_downloads_paused(a1, false).unwrap(), 1);
        assert!(set_st(
            DownloadStatus::Queued,
            DownloadStatus::Downloading,
            None
        ));
        assert!(
            store
                .mark_download_completed(
                    "dl-1b",
                    "src-new",
                    1_400_000_000,
                    "hls/playlist.m3u8",
                    true,
                    &d1.snapshot
                )
                .unwrap()
        );
        let done = store.download_for_item(a1, "mov-1").unwrap().unwrap();
        assert_eq!(
            (
                done.status,
                done.media_source_id.as_str(),
                done.etag,
                done.has_poster
            ),
            (DownloadStatus::Completed, "src-new", None, true)
        );
        assert_eq!(
            store.completed_reconcile_rows().unwrap(),
            vec![ReconcileDownloadRow {
                download_id: "dl-1b".into(),
                media_rel_path: Some("hls/playlist.m3u8".into()),
                has_poster: true,
            }]
        );
        store.clear_download_poster("dl-1b").unwrap();
        assert!(!store.download_by_id("dl-1b").unwrap().unwrap().has_poster);

        let rec = |acc, item, pos, played, ts| {
            store.record_offline_playback(&sample_pending_report(acc, item, pos, played, ts))
        };
        rec(a1, "mov-1", 100_000, false, 10_000).unwrap();
        rec(a1, "mov-1", 420_000, true, 20_000).unwrap();
        rec(a3, "mov-9", 50_000, false, 15_000).unwrap();
        let reports = store.pending_playback_reports().unwrap();
        assert_eq!(
            (reports.len(), reports[1].revision, reports[1].position_ms),
            (2, 2, 420_000)
        );

        assert!(
            !store
                .apply_server_playback_state_if_unchanged(a1, "mov-1", 1, 900_000, false)
                .unwrap()
        );
        assert_eq!(
            store
                .download_for_item(a1, "mov-1")
                .unwrap()
                .unwrap()
                .resume_position_ms,
            420_000
        );
        assert!(
            store
                .apply_server_playback_state_if_unchanged(a1, "mov-1", 2, 900_000, false)
                .unwrap()
        );
        let synced = store.download_for_item(a1, "mov-1").unwrap().unwrap();
        assert_eq!(
            (synced.resume_position_ms, synced.is_played),
            (900_000, false)
        );
        assert_eq!(store.pending_playback_reports().unwrap().len(), 1);

        store
            .delete_pending_playback_report(a3, "mov-9", Some(99))
            .unwrap();
        assert_eq!(store.pending_playback_reports().unwrap().len(), 1);
        store
            .update_download_playback_state(a3, "mov-9", 75_000, true, true)
            .unwrap();
        assert!(store.pending_playback_reports().unwrap().is_empty());
        assert_eq!(
            store
                .download_by_id("dl-3")
                .unwrap()
                .unwrap()
                .resume_position_ms,
            75_000
        );

        assert!(set_st(
            DownloadStatus::Completed,
            DownloadStatus::Failed,
            Some(DownloadFailureReason::MissingFiles)
        ));
        let missing = store.download_by_id("dl-1b").unwrap().unwrap();
        assert_eq!(
            (
                missing.bytes_downloaded,
                missing.media_rel_path,
                missing.etag,
                missing.has_poster
            ),
            (0, None, None, false)
        );

        assert_eq!(
            store.download_ids_for_server("srv-2").unwrap(),
            vec!["dl-3"]
        );
        store.remove_account(a2).unwrap();
        assert_eq!(store.download_by_id("dl-2").unwrap(), None);
        store.remove_server("srv-2").unwrap();
        assert_eq!(store.download_by_id("dl-3").unwrap(), None);
        assert!(rec("missing-account", "mov-1", 1, true, 1).is_err());
    }

    #[test]
    fn downloads_ordering_reorder_corrupt_metadata_and_scoped_delete() {
        let tmp = tempfile::tempdir().unwrap();
        let store = SqliteStore::open(tmp.path().to_str().unwrap()).unwrap();
        let session = sample_session();
        store.save_session(&session).unwrap();
        let acc = &session.account_id;

        let mut d1 = sample_stored_download("dl-1", acc, "ep-1", Some("ser-1"));
        (d1.season_number, d1.episode_number) = (Some(2), Some(1));
        let mut d2 = sample_stored_download("dl-2", acc, "ep-2", Some("ser-1"));
        (d2.season_number, d2.episode_number) = (None, None);
        let mut d3 = sample_stored_download("dl-3", acc, "ep-3", Some("ser-1"));
        (d3.season_number, d3.episode_number) = (Some(1), Some(1));
        let d4 = sample_stored_download("dl-4", acc, "mov-4", None);
        store.upsert_downloads(&[d1, d2, d3, d4]).unwrap();

        let series_ids: Vec<String> = store
            .downloads_for_series(acc, "ser-1")
            .unwrap()
            .into_iter()
            .map(|d| d.download_id)
            .collect();
        assert_eq!(series_ids, vec!["dl-3", "dl-1", "dl-2"]);

        assert!(
            store
                .update_download_status(
                    "dl-1",
                    DownloadStatus::Queued,
                    DownloadStatus::Downloading,
                    None
                )
                .unwrap()
        );
        assert!(
            store
                .mark_download_completed(
                    "dl-1",
                    "src-ep-1",
                    500,
                    "media.mkv",
                    false,
                    &OfflineItemSnapshot::default()
                )
                .unwrap()
        );
        store
            .reorder_downloads(
                acc,
                &[
                    "dl-1".into(),
                    "dl-3".into(),
                    "missing".into(),
                    "dl-3".into(),
                ],
            )
            .unwrap();
        assert_eq!(
            store.next_queued_download_id(acc).unwrap(),
            Some("dl-3".into())
        );

        store
            .lock()
            .unwrap()
            .conn
            .execute(
                "UPDATE downloads SET metadata_json = '{corrupt' WHERE account_id = ?1",
                params![acc],
            )
            .unwrap();
        assert!(store.download_by_id("dl-4").is_err());
        assert_eq!(store.download_summaries_for_account(acc).unwrap().len(), 4);
        assert_eq!(store.completed_reconcile_rows().unwrap().len(), 1);
        assert_eq!(
            store
                .delete_downloads(DownloadDeleteQuery::Series {
                    account_id: acc,
                    series_id: "ser-1",
                    completed_only: true
                })
                .unwrap(),
            vec!["dl-1"]
        );
        assert_eq!(
            store
                .delete_downloads(DownloadDeleteQuery::Item("dl-4"))
                .unwrap(),
            vec!["dl-4"]
        );
        assert!(
            store
                .delete_downloads(DownloadDeleteQuery::Item("dl-4"))
                .unwrap()
                .is_empty()
        );
        assert_eq!(
            store
                .delete_downloads(DownloadDeleteQuery::Account(acc))
                .unwrap()
                .len(),
            2
        );
        assert!(store.all_download_ids().unwrap().is_empty());
    }
}
