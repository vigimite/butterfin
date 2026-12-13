use rusqlite::{Connection, Transaction, TransactionBehavior, params};

use crate::domain::{ButterfinError, ServerEndpointKind, ServerUrl, classify_endpoint_kind};

use super::storage_err;

pub(super) struct Migration {
    pub(super) version: u32,
    pub(super) sql: &'static str,
    #[allow(clippy::type_complexity)]
    pub(super) hook: Option<fn(&Transaction<'_>) -> Result<(), ButterfinError>>,
}

const MIGRATIONS: &[Migration] = &[
    Migration {
        version: 1,
        sql: include_str!("migrations/0001_initial_schema.sql"),
        hook: None,
    },
    Migration {
        version: 2,
        sql: include_str!("migrations/0002_clear_home_cache_v2.sql"),
        hook: None,
    },
    Migration {
        version: 3,
        sql: include_str!("migrations/0003_clear_home_cache_v3.sql"),
        hook: None,
    },
    Migration {
        version: 4,
        sql: include_str!("migrations/0004_clear_home_cache_v4.sql"),
        hook: None,
    },
    Migration {
        version: 5,
        sql: include_str!("migrations/0005_library_view_preferences.sql"),
        hook: None,
    },
    Migration {
        version: 6,
        sql: include_str!("migrations/0006_clear_home_cache_v6.sql"),
        hook: None,
    },
    Migration {
        version: 7,
        sql: include_str!("migrations/0007_multi_account.sql"),
        hook: None,
    },
    Migration {
        version: 8,
        sql: include_str!("migrations/0008_account_pin.sql"),
        hook: None,
    },
    Migration {
        version: 9,
        sql: include_str!("migrations/0009_unified_continue_watching.sql"),
        hook: None,
    },
    Migration {
        version: 10,
        sql: include_str!("migrations/0010_dual_server_urls.sql"),
        hook: Some(backfill_server_endpoints),
    },
    Migration {
        version: 11,
        sql: include_str!("migrations/0011_series_track_preferences.sql"),
        hook: None,
    },
    Migration {
        version: 12,
        sql: include_str!("migrations/0012_home_layout_preferences.sql"),
        hook: None,
    },
    Migration {
        version: 13,
        sql: include_str!("migrations/0013_offline_downloads.sql"),
        hook: None,
    },
];

#[cfg(test)]
pub(super) const LATEST_VERSION: u32 = match MIGRATIONS.last() {
    Some(migration) => migration.version,
    None => 0,
};

pub(super) fn apply(conn: &mut Connection) -> Result<(), ButterfinError> {
    apply_migrations(conn, MIGRATIONS)
}

fn apply_migrations(conn: &mut Connection, migrations: &[Migration]) -> Result<(), ButterfinError> {
    let latest_version = migrations.last().map_or(0, |migration| migration.version);
    let mut current = user_version(conn)?;
    ensure_supported_version(current, latest_version)?;

    for migration in migrations {
        if migration.version <= current {
            continue;
        }
        let tx = conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(|err| migration_err(migration.version, err))?;
        current = user_version(&tx)?;
        ensure_supported_version(current, latest_version)?;
        if migration.version <= current {
            continue;
        }
        tx.execute_batch(migration.sql)
            .map_err(|err| migration_err(migration.version, err))?;
        if let Some(hook) = migration.hook {
            hook(&tx)?;
        }
        tx.pragma_update(None, "user_version", migration.version)
            .map_err(|err| migration_err(migration.version, err))?;
        tx.commit()
            .map_err(|err| migration_err(migration.version, err))?;
        current = migration.version;
    }

    Ok(())
}

fn ensure_supported_version(current: u32, latest_version: u32) -> Result<(), ButterfinError> {
    if current > latest_version {
        return Err(ButterfinError::Storage {
            reason: format!(
                "database schema version {current} is newer than supported version {latest_version}"
            ),
        });
    }
    Ok(())
}

fn user_version(conn: &Connection) -> Result<u32, ButterfinError> {
    conn.pragma_query_value(None, "user_version", |row| row.get(0))
        .map_err(storage_err)
}

fn migration_err(version: u32, err: rusqlite::Error) -> ButterfinError {
    ButterfinError::Storage {
        reason: format!("migration v{version}: {err}"),
    }
}

fn backfill_server_endpoints(tx: &Transaction<'_>) -> Result<(), ButterfinError> {
    let rows: Vec<(String, String)> = {
        let mut stmt = tx
            .prepare("SELECT server_id, server_url FROM servers")
            .map_err(|err| migration_err(10, err))?;
        let mapped = stmt
            .query_map([], |row| Ok((row.get(0)?, row.get(1)?)))
            .map_err(|err| migration_err(10, err))?;
        mapped
            .collect::<Result<Vec<_>, _>>()
            .map_err(|err| migration_err(10, err))?
    };

    let mut update_local = tx
        .prepare(
            "UPDATE servers SET server_url = ?1, local_url = ?1, remote_url = NULL WHERE server_id = ?2",
        )
        .map_err(|err| migration_err(10, err))?;
    let mut update_remote = tx
        .prepare(
            "UPDATE servers SET server_url = ?1, local_url = NULL, remote_url = ?1 WHERE server_id = ?2",
        )
        .map_err(|err| migration_err(10, err))?;

    for (server_id, raw_url) in rows {
        let Ok(parsed) = ServerUrl::parse(&raw_url) else {
            continue;
        };
        match classify_endpoint_kind(&parsed) {
            ServerEndpointKind::Local => {
                update_local
                    .execute(params![parsed.as_str(), server_id])
                    .map_err(|err| migration_err(10, err))?;
            }
            ServerEndpointKind::Remote => {
                update_remote
                    .execute(params![parsed.as_str(), server_id])
                    .map_err(|err| migration_err(10, err))?;
            }
        }
    }

    Ok(())
}

#[cfg(test)]
mod tests {
    use rusqlite::{OptionalExtension, params};

    use super::*;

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

    #[test]
    fn migrations_are_sequential_and_gap_free() {
        assert!(!MIGRATIONS.is_empty());
        for (idx, migration) in MIGRATIONS.iter().enumerate() {
            assert_eq!(migration.version, (idx as u32) + 1);
            assert!(!migration.sql.trim().is_empty() || migration.hook.is_some());
        }
        assert_eq!(LATEST_VERSION, MIGRATIONS.len() as u32);
    }

    #[test]
    fn failing_sql_migration_rolls_back_ddl_dml_and_user_version() {
        let mut conn = Connection::open_in_memory().unwrap();
        apply(&mut conn).unwrap();
        conn.execute(
            "INSERT INTO meta (key, value) VALUES ('sentinel', 'before')",
            [],
        )
        .unwrap();

        let failing = [Migration {
            version: LATEST_VERSION + 1,
            sql: "CREATE TABLE rolled_back_table (id INTEGER PRIMARY KEY);
                  UPDATE meta SET value = 'mutated' WHERE key = 'sentinel';
                  INSERT INTO nonexistent_table (id) VALUES (1);",
            hook: None,
        }];

        assert!(matches!(
            apply_migrations(&mut conn, &failing),
            Err(ButterfinError::Storage { .. })
        ));
        assert_eq!(user_version(&conn).unwrap(), LATEST_VERSION);
        assert!(!table_exists(&conn, "rolled_back_table"));

        let sentinel: String = conn
            .query_row("SELECT value FROM meta WHERE key = 'sentinel'", [], |row| {
                row.get(0)
            })
            .unwrap();
        assert_eq!(sentinel, "before");
    }

    #[test]
    fn failing_hook_migration_rolls_back_sql_and_user_version() {
        fn failing_hook(tx: &Transaction<'_>) -> Result<(), ButterfinError> {
            tx.execute(
                "UPDATE meta SET value = 'mutated-by-hook' WHERE key = 'sentinel'",
                [],
            )
            .map_err(storage_err)?;
            Err(ButterfinError::Storage {
                reason: "simulated hook failure".into(),
            })
        }

        let mut conn = Connection::open_in_memory().unwrap();
        apply(&mut conn).unwrap();
        conn.execute(
            "INSERT INTO meta (key, value) VALUES ('sentinel', 'before')",
            [],
        )
        .unwrap();

        let failing = [Migration {
            version: LATEST_VERSION + 1,
            sql: "CREATE TABLE hook_rolled_back (id INTEGER PRIMARY KEY);",
            hook: Some(failing_hook),
        }];

        assert!(matches!(
            apply_migrations(&mut conn, &failing),
            Err(ButterfinError::Storage { .. })
        ));
        assert_eq!(user_version(&conn).unwrap(), LATEST_VERSION);
        assert!(!table_exists(&conn, "hook_rolled_back"));

        let sentinel: String = conn
            .query_row("SELECT value FROM meta WHERE key = 'sentinel'", [], |row| {
                row.get(0)
            })
            .unwrap();
        assert_eq!(sentinel, "before");
    }

    #[test]
    fn hook_migration_commits_changes_and_advances_user_version() {
        fn succeeding_hook(tx: &Transaction<'_>) -> Result<(), ButterfinError> {
            tx.execute(
                "INSERT INTO meta (key, value) VALUES ('migrated_by_hook', 'yes')",
                [],
            )
            .map_err(storage_err)?;
            Ok(())
        }

        let mut conn = Connection::open_in_memory().unwrap();
        apply(&mut conn).unwrap();

        let next = [Migration {
            version: LATEST_VERSION + 1,
            sql: "CREATE TABLE hook_created (id INTEGER PRIMARY KEY);",
            hook: Some(succeeding_hook),
        }];

        apply_migrations(&mut conn, &next).unwrap();
        assert_eq!(user_version(&conn).unwrap(), LATEST_VERSION + 1);
        assert!(table_exists(&conn, "hook_created"));

        let value: String = conn
            .query_row(
                "SELECT value FROM meta WHERE key = 'migrated_by_hook'",
                [],
                |row| row.get(0),
            )
            .unwrap();
        assert_eq!(value, "yes");
    }

    #[test]
    fn partial_multi_step_failure_commits_prior_step_and_rolls_back_failing_step() {
        let mut conn = Connection::open_in_memory().unwrap();
        apply(&mut conn).unwrap();

        let steps = [
            Migration {
                version: LATEST_VERSION + 1,
                sql: "CREATE TABLE v5_committed (id INTEGER PRIMARY KEY);
                      INSERT INTO meta (key, value) VALUES ('v5', 'done');",
                hook: None,
            },
            Migration {
                version: LATEST_VERSION + 2,
                sql: "CREATE TABLE v6_rolled_back (id INTEGER PRIMARY KEY);
                      UPDATE meta SET value = 'corrupted' WHERE key = 'v5';
                      INSERT INTO nonexistent_table (id) VALUES (1);",
                hook: None,
            },
        ];

        assert!(matches!(
            apply_migrations(&mut conn, &steps),
            Err(ButterfinError::Storage { .. })
        ));
        assert_eq!(user_version(&conn).unwrap(), LATEST_VERSION + 1);
        assert!(table_exists(&conn, "v5_committed"));
        assert!(!table_exists(&conn, "v6_rolled_back"));

        let value: String = conn
            .query_row("SELECT value FROM meta WHERE key = 'v5'", [], |row| {
                row.get(0)
            })
            .unwrap();
        assert_eq!(value, "done");
    }
}
