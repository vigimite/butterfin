use std::fs;
use std::path::Path;
use std::sync::Mutex;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use rusqlite::{Connection, OptionalExtension, params};
use uuid::Uuid;

use crate::domain::presentation::{
    DEFAULT_SEEK_BACK_SECONDS, DEFAULT_SEEK_FORWARD_SECONDS, is_valid_seek_interval,
};
use crate::domain::{
    AccentPalette, ActiveSession, AppSettings, ButterfinError, HomeFeed, LocalStore, ServerUrl,
};

const SCHEMA_VERSION: u32 = 4;
const DEVICE_ID_KEY: &str = "device_id";
const ACCENT_PALETTE_KEY: &str = "accent_palette";
const MAX_BITRATE_BPS_KEY: &str = "max_bitrate_bps";
const SEEK_BACK_SECONDS_KEY: &str = "seek_back_seconds";
const SEEK_FORWARD_SECONDS_KEY: &str = "seek_forward_seconds";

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
        let conn = Connection::open(db_path).map_err(storage_err)?;
        conn.busy_timeout(Duration::from_secs(5))
            .map_err(storage_err)?;
        conn.pragma_update(None, "journal_mode", "WAL")
            .map_err(storage_err)?;

        conn.execute_batch(
            "CREATE TABLE IF NOT EXISTS meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS active_session (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                server_url TEXT NOT NULL,
                server_name TEXT NOT NULL,
                server_id TEXT NOT NULL,
                user_id TEXT NOT NULL,
                username TEXT NOT NULL,
                access_token TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS home_cache (
                cache_key TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            );",
        )
        .map_err(storage_err)?;

        let version: u32 = conn
            .query_row("PRAGMA user_version", [], |row| row.get(0))
            .map_err(storage_err)?;
        if version < SCHEMA_VERSION {
            conn.execute_batch(&format!(
                "DELETE FROM home_cache; PRAGMA user_version = {SCHEMA_VERSION};"
            ))
            .map_err(storage_err)?;
        }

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
            Some(json) => serde_json::from_str(&json)
                .map(Some)
                .map_err(|e| ButterfinError::Storage {
                    reason: format!("corrupt home cache: {e}"),
                }),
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
        let seek_forward_seconds =
            seek_interval_meta(&conn, SEEK_FORWARD_SECONDS_KEY, DEFAULT_SEEK_FORWARD_SECONDS)?;
        Ok(AppSettings {
            accent,
            max_bitrate_bps,
            seek_back_seconds,
            seek_forward_seconds,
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

        tx.commit().map_err(storage_err)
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

fn meta_value(conn: &Connection, key: &str) -> Result<Option<String>, ButterfinError> {
    conn.query_row("SELECT value FROM meta WHERE key = ?1", params![key], |row| {
        row.get(0)
    })
    .optional()
    .map_err(storage_err)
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
        CardAspect, CardBadge, CardClickAction, ItemMetadata, ItemSubtitle, LibraryKind,
        LibrarySummary, MediaCard, MediaKind, MediaRail, RailKind,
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
                        image_url: Some(
                            "https://jellyfin.example.com/Items/item-1/Images/Backdrop/0?maxWidth=480"
                                .into(),
                        ),
                        backdrop_url: Some(
                            "https://jellyfin.example.com/Items/item-1/Images/Backdrop/0?maxWidth=1280"
                                .into(),
                        ),
                        progress_fraction: Some(0.5),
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

    #[test]
    fn persists_device_id_session_and_home_feed_round_trip() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap();

        let store1 = SqliteStore::open(data_dir).unwrap();
        let first_device_id = store1.device_id().unwrap();
        assert!(!first_device_id.is_empty());
        assert!(store1.session().unwrap().is_none());

        let session = ActiveSession {
            server_url: ServerUrl::parse("https://jellyfin.example.com").unwrap(),
            server_name: "Home".into(),
            server_id: "srv-1".into(),
            user_id: "usr-1".into(),
            username: "alice".into(),
            access_token: "secret-tok".into(),
        };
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
                 INSERT INTO meta (key, value) VALUES ('device_id', 'existing-dev-id');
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
                 INSERT INTO home_cache (cache_key, payload_json, updated_at)
                 VALUES ('srv-1:usr-1:tv', '{\"libraries\":[],\"rails\":[{\"id\":\"continue-watching\",\"title\":\"Continue Watching\"}]}', 1700000000);
                 PRAGMA user_version = 2;",
            )
            .unwrap();
        }

        let store = SqliteStore::open(data_dir).unwrap();
        assert_eq!(store.device_id().unwrap(), "existing-dev-id");
        assert_eq!(store.home_cache("srv-1:usr-1:tv").unwrap(), None);

        let feed = sample_home_feed();
        store.save_home_cache("srv-1:usr-1:tv", &feed).unwrap();
        drop(store);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.home_cache("srv-1:usr-1:tv").unwrap(), Some(feed));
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
        };
        store1.save_settings(&custom).unwrap();
        store1.delete_session().unwrap();
        drop(store1);

        let store2 = SqliteStore::open(data_dir).unwrap();
        assert_eq!(store2.settings().unwrap(), custom);

        let cleared_bitrate = AppSettings {
            accent: AccentPalette::Lavender,
            max_bitrate_bps: None,
            seek_back_seconds: 5,
            seek_forward_seconds: 60,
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
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.settings().unwrap(), AppSettings::default());
        drop(reopened);

        let conn = Connection::open(&db_path).unwrap();
        upsert_meta(&conn, MAX_BITRATE_BPS_KEY, "0").unwrap();
        upsert_meta(&conn, SEEK_BACK_SECONDS_KEY, "4").unwrap();
        upsert_meta(&conn, SEEK_FORWARD_SECONDS_KEY, "121").unwrap();
        drop(conn);

        let reopened = SqliteStore::open(data_dir).unwrap();
        assert_eq!(reopened.settings().unwrap(), AppSettings::default());
    }
}
