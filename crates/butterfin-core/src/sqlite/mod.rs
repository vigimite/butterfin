mod migrations;

use std::collections::HashMap;
use std::fs;
use std::path::Path;
use std::sync::Mutex;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use rusqlite::{Connection, OptionalExtension, params};
use uuid::Uuid;

use crate::domain::presentation::{
    DEFAULT_IDLE_TIMEOUT_MINUTES, DEFAULT_SEEK_BACK_SECONDS, DEFAULT_SEEK_FORWARD_SECONDS,
    is_valid_idle_timeout_minutes, is_valid_seek_interval,
};
use crate::domain::{
    AccentPalette, ActiveSession, AppSettings, ButterfinError, HomeFeed, LibraryViewPreferences,
    LocalStore, SegmentSkipMode, SegmentSkipPreferences, ServerUrl, SubtitleBackground,
    SubtitleColor, SubtitleEdge, SubtitlePosition, SubtitleSize, SubtitleStyle,
};

const DEVICE_ID_KEY: &str = "device_id";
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

pub(crate) struct SqliteStore {
    conn: Mutex<Connection>,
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
            conn: Mutex::new(conn),
        })
    }

    fn lock(&self) -> Result<std::sync::MutexGuard<'_, Connection>, ButterfinError> {
        self.conn.lock().map_err(|_| ButterfinError::Storage {
            reason: "database lock poisoned".into(),
        })
    }
}

impl LocalStore for SqliteStore {
    fn device_id(&self) -> Result<String, ButterfinError> {
        let conn = self.lock()?;
        if let Some(id) = meta_value(&conn, DEVICE_ID_KEY)? {
            return Ok(id);
        }

        let created = Uuid::new_v4().to_string();
        conn.execute(
            "INSERT INTO meta (key, value) VALUES (?1, ?2)",
            params![DEVICE_ID_KEY, created],
        )
        .map_err(storage_err)?;
        Ok(created)
    }

    fn session(&self) -> Result<Option<ActiveSession>, ButterfinError> {
        let conn = self.lock()?;
        let row: Option<(String, String, String, String, String, String)> = conn
            .query_row(
                "SELECT server_url, server_name, server_id, user_id, username, access_token
                 FROM active_session
                 WHERE id = 1",
                [],
                |row| {
                    Ok((
                        row.get(0)?,
                        row.get(1)?,
                        row.get(2)?,
                        row.get(3)?,
                        row.get(4)?,
                        row.get(5)?,
                    ))
                },
            )
            .optional()
            .map_err(storage_err)?;

        match row {
            None => Ok(None),
            Some((server_url, server_name, server_id, user_id, username, access_token)) => {
                let server_url =
                    ServerUrl::parse(&server_url).map_err(|e| ButterfinError::Storage {
                        reason: format!("stored session URL is invalid: {e}"),
                    })?;
                Ok(Some(ActiveSession {
                    server_url,
                    server_name,
                    server_id,
                    user_id,
                    username,
                    access_token,
                }))
            }
        }
    }

    fn save_session(&self, session: &ActiveSession) -> Result<(), ButterfinError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO active_session
                (id, server_url, server_name, server_id, user_id, username, access_token)
             VALUES (1, ?1, ?2, ?3, ?4, ?5, ?6)
             ON CONFLICT(id) DO UPDATE SET
                server_url = excluded.server_url,
                server_name = excluded.server_name,
                server_id = excluded.server_id,
                user_id = excluded.user_id,
                username = excluded.username,
                access_token = excluded.access_token",
            params![
                session.server_url.as_str(),
                session.server_name,
                session.server_id,
                session.user_id,
                session.username,
                session.access_token,
            ],
        )
        .map_err(storage_err)?;
        Ok(())
    }

    fn delete_session(&self) -> Result<(), ButterfinError> {
        let conn = self.lock()?;
        conn.execute_batch("DELETE FROM active_session; DELETE FROM home_cache;")
            .map_err(storage_err)
    }

    fn home_cache(&self, cache_key: &str) -> Result<Option<HomeFeed>, ButterfinError> {
        let conn = self.lock()?;
        let payload: Option<String> = conn
            .query_row(
                "SELECT payload_json FROM home_cache WHERE cache_key = ?1",
                params![cache_key],
                |row| row.get(0),
            )
            .optional()
            .map_err(storage_err)?;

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

    fn save_home_cache(&self, cache_key: &str, feed: &HomeFeed) -> Result<(), ButterfinError> {
        let json = serde_json::to_string(feed).map_err(|e| ButterfinError::Storage {
            reason: format!("serialize home cache: {e}"),
        })?;
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs() as i64;

        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO home_cache (cache_key, payload_json, updated_at)
             VALUES (?1, ?2, ?3)
             ON CONFLICT(cache_key) DO UPDATE SET
                payload_json = excluded.payload_json,
                updated_at = excluded.updated_at",
            params![cache_key, json, now],
        )
        .map_err(storage_err)?;
        Ok(())
    }

    fn settings(&self) -> Result<AppSettings, ButterfinError> {
        let conn = self.lock()?;
        let accent = meta_value(&conn, ACCENT_PALETTE_KEY)?
            .and_then(|raw| AccentPalette::from_key(&raw))
            .unwrap_or_default();
        let max_bitrate_bps = meta_value(&conn, MAX_BITRATE_BPS_KEY)?
            .and_then(|raw| raw.trim().parse::<u32>().ok())
            .filter(|&bps| bps > 0);
        let seek_back_seconds =
            seek_interval_meta(&conn, SEEK_BACK_SECONDS_KEY, DEFAULT_SEEK_BACK_SECONDS)?;
        let seek_forward_seconds = seek_interval_meta(
            &conn,
            SEEK_FORWARD_SECONDS_KEY,
            DEFAULT_SEEK_FORWARD_SECONDS,
        )?;
        let subtitle_style = SubtitleStyle {
            size: meta_value(&conn, SUBTITLE_SIZE_KEY)?
                .and_then(|raw| SubtitleSize::from_key(&raw))
                .unwrap_or_default(),
            color: meta_value(&conn, SUBTITLE_COLOR_KEY)?
                .and_then(|raw| SubtitleColor::from_key(&raw))
                .unwrap_or_default(),
            background: meta_value(&conn, SUBTITLE_BACKGROUND_KEY)?
                .and_then(|raw| SubtitleBackground::from_key(&raw))
                .unwrap_or_default(),
            edge: meta_value(&conn, SUBTITLE_EDGE_KEY)?
                .and_then(|raw| SubtitleEdge::from_key(&raw))
                .unwrap_or_default(),
            position: meta_value(&conn, SUBTITLE_POSITION_KEY)?
                .and_then(|raw| SubtitlePosition::from_key(&raw))
                .unwrap_or_default(),
        };
        let segment_skip_preferences = SegmentSkipPreferences {
            intro: segment_skip_mode_meta(&conn, SEGMENT_SKIP_INTRO_KEY)?,
            recap: segment_skip_mode_meta(&conn, SEGMENT_SKIP_RECAP_KEY)?,
            outro: segment_skip_mode_meta(&conn, SEGMENT_SKIP_OUTRO_KEY)?,
            preview: segment_skip_mode_meta(&conn, SEGMENT_SKIP_PREVIEW_KEY)?,
            commercial: segment_skip_mode_meta(&conn, SEGMENT_SKIP_COMMERCIAL_KEY)?,
        };
        let auto_play_next_episode = bool_meta(&conn, AUTO_PLAY_NEXT_EPISODE_KEY, true)?;
        let idle_timeout_minutes = idle_timeout_meta(&conn, IDLE_TIMEOUT_MINUTES_KEY)?;
        Ok(AppSettings {
            accent,
            max_bitrate_bps,
            seek_back_seconds,
            seek_forward_seconds,
            subtitle_style,
            segment_skip_preferences,
            auto_play_next_episode,
            idle_timeout_minutes,
        })
    }

    fn save_settings(&self, settings: &AppSettings) -> Result<(), ButterfinError> {
        let mut conn = self.lock()?;
        let tx = conn.transaction().map_err(storage_err)?;
        upsert_meta(&tx, ACCENT_PALETTE_KEY, settings.accent.as_key())?;

        match settings.max_bitrate_bps {
            Some(bps) => upsert_meta(&tx, MAX_BITRATE_BPS_KEY, &bps.to_string())?,
            None => {
                tx.execute(
                    "DELETE FROM meta WHERE key = ?1",
                    params![MAX_BITRATE_BPS_KEY],
                )
                .map_err(storage_err)?;
            }
        }

        upsert_meta(
            &tx,
            SEEK_BACK_SECONDS_KEY,
            &settings.seek_back_seconds.to_string(),
        )?;
        upsert_meta(
            &tx,
            SEEK_FORWARD_SECONDS_KEY,
            &settings.seek_forward_seconds.to_string(),
        )?;
        upsert_meta(
            &tx,
            SUBTITLE_SIZE_KEY,
            settings.subtitle_style.size.as_key(),
        )?;
        upsert_meta(
            &tx,
            SUBTITLE_COLOR_KEY,
            settings.subtitle_style.color.as_key(),
        )?;
        upsert_meta(
            &tx,
            SUBTITLE_BACKGROUND_KEY,
            settings.subtitle_style.background.as_key(),
        )?;
        upsert_meta(
            &tx,
            SUBTITLE_EDGE_KEY,
            settings.subtitle_style.edge.as_key(),
        )?;
        upsert_meta(
            &tx,
            SUBTITLE_POSITION_KEY,
            settings.subtitle_style.position.as_key(),
        )?;
        upsert_meta(
            &tx,
            SEGMENT_SKIP_INTRO_KEY,
            settings.segment_skip_preferences.intro.as_key(),
        )?;
        upsert_meta(
            &tx,
            SEGMENT_SKIP_RECAP_KEY,
            settings.segment_skip_preferences.recap.as_key(),
        )?;
        upsert_meta(
            &tx,
            SEGMENT_SKIP_OUTRO_KEY,
            settings.segment_skip_preferences.outro.as_key(),
        )?;
        upsert_meta(
            &tx,
            SEGMENT_SKIP_PREVIEW_KEY,
            settings.segment_skip_preferences.preview.as_key(),
        )?;
        upsert_meta(
            &tx,
            SEGMENT_SKIP_COMMERCIAL_KEY,
            settings.segment_skip_preferences.commercial.as_key(),
        )?;
        upsert_meta(
            &tx,
            AUTO_PLAY_NEXT_EPISODE_KEY,
            if settings.auto_play_next_episode {
                "true"
            } else {
                "false"
            },
        )?;
        match settings.idle_timeout_minutes {
            Some(minutes) => upsert_meta(&tx, IDLE_TIMEOUT_MINUTES_KEY, &minutes.to_string())?,
            None => upsert_meta(&tx, IDLE_TIMEOUT_MINUTES_KEY, IDLE_TIMEOUT_OFF_VALUE)?,
        }

        tx.commit().map_err(storage_err)
    }

    fn library_view_preferences(
        &self,
        server_id: &str,
        user_id: &str,
    ) -> Result<HashMap<String, LibraryViewPreferences>, ButterfinError> {
        let conn = self.lock()?;
        let mut stmt = conn
            .prepare(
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

        let default = LibraryViewPreferences::default();
        let mut prefs_by_id = HashMap::new();
        for row in rows {
            let (library_id, payload_json) = row.map_err(storage_err)?;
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
            let conn = self.lock()?;
            conn.execute(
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
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO library_view_preferences (server_id, user_id, library_id, payload_json)
             VALUES (?1, ?2, ?3, ?4)
             ON CONFLICT(server_id, user_id, library_id) DO UPDATE SET
                payload_json = excluded.payload_json",
            params![server_id, user_id, library_id, json],
        )
        .map_err(storage_err)?;
        Ok(())
    }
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

fn seek_interval_meta(conn: &Connection, key: &str, default: u32) -> Result<u32, ButterfinError> {
    Ok(meta_value(conn, key)?
        .and_then(|raw| raw.trim().parse::<u32>().ok())
        .filter(|&seconds| is_valid_seek_interval(seconds))
        .unwrap_or(default))
}

fn segment_skip_mode_meta(conn: &Connection, key: &str) -> Result<SegmentSkipMode, ButterfinError> {
    Ok(meta_value(conn, key)?
        .and_then(|raw| SegmentSkipMode::from_key(&raw))
        .unwrap_or_default())
}

fn bool_meta(conn: &Connection, key: &str, default: bool) -> Result<bool, ButterfinError> {
    Ok(meta_value(conn, key)?
        .and_then(|raw| match raw.trim().to_ascii_lowercase().as_str() {
            "true" => Some(true),
            "false" => Some(false),
            _ => None,
        })
        .unwrap_or(default))
}

fn idle_timeout_meta(conn: &Connection, key: &str) -> Result<Option<u32>, ButterfinError> {
    let Some(raw) = meta_value(conn, key)? else {
        return Ok(Some(DEFAULT_IDLE_TIMEOUT_MINUTES));
    };
    let trimmed = raw.trim();
    if trimmed.eq_ignore_ascii_case(IDLE_TIMEOUT_OFF_VALUE) {
        return Ok(None);
    }
    Ok(Some(
        trimmed
            .parse::<u32>()
            .ok()
            .filter(|&minutes| is_valid_idle_timeout_minutes(minutes))
            .unwrap_or(DEFAULT_IDLE_TIMEOUT_MINUTES),
    ))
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
        CardAspect, CardBadge, CardClickAction, ItemMetadata, ItemSubtitle, LibraryFilters,
        LibraryKind, LibrarySortBy, LibrarySummary, MediaCard, MediaKind, MediaRail, RailKind,
        SortOrder, WatchStatusFilter,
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
                        library_name: "Movies".into(),
                    },
                    items: Vec::new(),
                },
            ],
        }
    }

    fn sample_session() -> ActiveSession {
        ActiveSession {
            server_url: ServerUrl::parse("https://jellyfin.example.com").unwrap(),
            server_name: "Home".into(),
            server_id: "srv-1".into(),
            user_id: "usr-1".into(),
            username: "alice".into(),
            access_token: "secret-tok".into(),
        }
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
        let conn = store.lock().unwrap();

        assert_eq!(read_user_version(&conn), migrations::LATEST_VERSION);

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
        assert_eq!(store2.session().unwrap(), Some(session));
        assert_eq!(store2.home_cache("srv-1:usr-1:tv").unwrap(), Some(feed));

        store2.delete_session().unwrap();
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
            read_user_version(&store.lock().unwrap()),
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
            read_user_version(&store.lock().unwrap()),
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
    fn opening_existing_v6_db_preserves_home_cache_without_reapplying() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();
        let db_path = tmp.path().join("butterfin.db");
        let feed = sample_home_feed();
        let feed_json = serde_json::to_string(&feed).unwrap();
        let original_updated_at = 1_700_000_123_i64;

        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO meta (key, value) VALUES ('device_id', 'v6-dev-id');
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
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            read_user_version(&store.lock().unwrap()),
            migrations::LATEST_VERSION
        );
        assert_eq!(store.device_id().unwrap(), "v6-dev-id");
        assert_eq!(store.session().unwrap(), Some(sample_session()));
        assert_eq!(store.home_cache("srv-1:usr-1:tv").unwrap(), Some(feed));
        assert!(
            store
                .library_view_preferences("srv-1", "usr-1")
                .unwrap()
                .is_empty()
        );

        let updated_at: i64 = store
            .lock()
            .unwrap()
            .query_row(
                "SELECT updated_at FROM home_cache WHERE cache_key = ?1",
                params!["srv-1:usr-1:tv"],
                |row| row.get(0),
            )
            .unwrap();
        assert_eq!(updated_at, original_updated_at);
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
        };
        let feed = sample_home_feed();
        store.save_session(&session).unwrap();
        store.save_settings(&settings).unwrap();
        store.save_home_cache("srv-1:usr-1:tv", &feed).unwrap();
        drop(store);

        for _ in 0..2 {
            let reopened = SqliteStore::open(data_dir).unwrap();
            assert_eq!(
                read_user_version(&reopened.lock().unwrap()),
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
                        read_user_version(&store.lock().unwrap()),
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
        let conn = reopened.lock().unwrap();
        assert_eq!(read_user_version(&conn), migrations::LATEST_VERSION);
        let mut integrity_stmt = conn.prepare("PRAGMA integrity_check").unwrap();
        let integrity: Vec<String> = integrity_stmt
            .query_map([], |row| row.get(0))
            .unwrap()
            .collect::<Result<_, _>>()
            .unwrap();
        assert_eq!(integrity, vec!["ok".to_string()]);
        drop(integrity_stmt);
        drop(conn);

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

        let session = ActiveSession {
            server_url: ServerUrl::parse("https://jellyfin.example.com").unwrap(),
            server_name: "Home".into(),
            server_id: "srv-1".into(),
            user_id: "usr-1".into(),
            username: "alice".into(),
            access_token: "secret-tok".into(),
        };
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
        };
        store1.save_settings(&custom).unwrap();
        store1.delete_session().unwrap();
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
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.settings().unwrap(), AppSettings::default());
        drop(reopened);

        let conn = Connection::open(&db_path).unwrap();
        upsert_meta(&conn, IDLE_TIMEOUT_MINUTES_KEY, "61").unwrap();
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(
            reopened.settings().unwrap().idle_timeout_minutes,
            Some(DEFAULT_IDLE_TIMEOUT_MINUTES)
        );
        drop(reopened);

        let conn = Connection::open(&db_path).unwrap();
        upsert_meta(&conn, AUTO_PLAY_NEXT_EPISODE_KEY, "  FALSE \n").unwrap();
        upsert_meta(&conn, IDLE_TIMEOUT_MINUTES_KEY, "  OFF \n").unwrap();
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert!(!reopened.settings().unwrap().auto_play_next_episode);
        assert_eq!(reopened.settings().unwrap().idle_timeout_minutes, None);
    }

    #[test]
    fn persists_library_view_preferences_isolated_by_session_and_survives_sign_out() {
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
        let session = ActiveSession {
            server_url: ServerUrl::parse("https://jellyfin.example.com").unwrap(),
            server_name: "Home".into(),
            server_id: "srv:1".into(),
            user_id: "usr:a".into(),
            username: "alice".into(),
            access_token: "secret-tok".into(),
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
        store1.delete_session().unwrap();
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
        drop(store2);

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
}
