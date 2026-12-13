use rusqlite::{Connection, TransactionBehavior};

use crate::domain::ButterfinError;

use super::storage_err;

pub(super) struct Migration {
    pub(super) version: u32,
    pub(super) sql: &'static str,
}

pub(super) const BASELINE_VERSION: u32 = 12;

const MIGRATIONS: &[Migration] = &[
    Migration {
        version: 12,
        sql: include_str!("migrations/0012_baseline_schema.sql"),
    },
    Migration {
        version: 13,
        sql: include_str!("migrations/0013_offline_downloads.sql"),
    },
];

#[cfg(test)]
pub(super) const LATEST_VERSION: u32 = match MIGRATIONS.last() {
    Some(migration) => migration.version,
    None => 0,
};

pub(super) fn apply(conn: &mut Connection) -> Result<(), ButterfinError> {
    apply_migrations(conn, MIGRATIONS, BASELINE_VERSION)
}

fn apply_migrations(
    conn: &mut Connection,
    migrations: &[Migration],
    min_version: u32,
) -> Result<(), ButterfinError> {
    let latest_version = migrations.last().map_or(0, |migration| migration.version);
    let mut current = user_version(conn)?;
    ensure_supported_version(current, min_version, latest_version)?;

    for migration in migrations {
        if migration.version <= current {
            continue;
        }
        let tx = conn
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(|err| migration_err(migration.version, err))?;
        current = user_version(&tx)?;
        ensure_supported_version(current, min_version, latest_version)?;
        if migration.version <= current {
            continue;
        }
        tx.execute_batch(migration.sql)
            .map_err(|err| migration_err(migration.version, err))?;
        tx.pragma_update(None, "user_version", migration.version)
            .map_err(|err| migration_err(migration.version, err))?;
        tx.commit()
            .map_err(|err| migration_err(migration.version, err))?;
        current = migration.version;
    }

    Ok(())
}

fn ensure_supported_version(
    current: u32,
    min_version: u32,
    latest_version: u32,
) -> Result<(), ButterfinError> {
    if current > latest_version {
        return Err(ButterfinError::Storage {
            reason: format!(
                "database schema version {current} is newer than supported version {latest_version}"
            ),
        });
    }
    if current > 0 && current < min_version {
        return Err(ButterfinError::Storage {
            reason: format!(
                "database schema version {current} is older than minimum supported version {min_version}"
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
        assert_eq!(MIGRATIONS[0].version, BASELINE_VERSION);
        for (idx, migration) in MIGRATIONS.iter().enumerate() {
            assert_eq!(migration.version, BASELINE_VERSION + (idx as u32));
            assert!(!migration.sql.trim().is_empty());
        }
        assert_eq!(
            LATEST_VERSION,
            BASELINE_VERSION + (MIGRATIONS.len() as u32) - 1
        );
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
        }];

        assert!(matches!(
            apply_migrations(&mut conn, &failing, BASELINE_VERSION),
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
    fn partial_multi_step_failure_commits_prior_step_and_rolls_back_failing_step() {
        let mut conn = Connection::open_in_memory().unwrap();
        apply(&mut conn).unwrap();

        let steps = [
            Migration {
                version: LATEST_VERSION + 1,
                sql: "CREATE TABLE committed_step (id INTEGER PRIMARY KEY);
                      INSERT INTO meta (key, value) VALUES ('step', 'done');",
            },
            Migration {
                version: LATEST_VERSION + 2,
                sql: "CREATE TABLE rolled_back_step (id INTEGER PRIMARY KEY);
                      UPDATE meta SET value = 'corrupted' WHERE key = 'step';
                      INSERT INTO nonexistent_table (id) VALUES (1);",
            },
        ];

        assert!(matches!(
            apply_migrations(&mut conn, &steps, BASELINE_VERSION),
            Err(ButterfinError::Storage { .. })
        ));
        assert_eq!(user_version(&conn).unwrap(), LATEST_VERSION + 1);
        assert!(table_exists(&conn, "committed_step"));
        assert!(!table_exists(&conn, "rolled_back_step"));

        let value: String = conn
            .query_row("SELECT value FROM meta WHERE key = 'step'", [], |row| {
                row.get(0)
            })
            .unwrap();
        assert_eq!(value, "done");
    }
}
