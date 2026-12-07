CREATE TABLE IF NOT EXISTS servers (
    server_id TEXT PRIMARY KEY,
    server_url TEXT NOT NULL,
    server_name TEXT NOT NULL,
    last_used_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS accounts (
    account_id TEXT PRIMARY KEY,
    server_id TEXT NOT NULL REFERENCES servers(server_id) ON DELETE CASCADE,
    user_id TEXT NOT NULL,
    username TEXT NOT NULL,
    avatar_url TEXT,
    access_token TEXT NOT NULL,
    last_used_at INTEGER NOT NULL,
    UNIQUE(server_id, user_id)
);

INSERT INTO servers (server_id, server_url, server_name, last_used_at)
SELECT
    server_id,
    server_url,
    server_name,
    CAST(strftime('%s', 'now') AS INTEGER)
FROM active_session
WHERE id = 1
ON CONFLICT(server_id) DO UPDATE SET
    server_url = excluded.server_url,
    server_name = excluded.server_name,
    last_used_at = excluded.last_used_at;

INSERT INTO accounts (
    account_id,
    server_id,
    user_id,
    username,
    avatar_url,
    access_token,
    last_used_at
)
SELECT
    server_id || ':' || user_id,
    server_id,
    user_id,
    username,
    NULL,
    access_token,
    CAST(strftime('%s', 'now') AS INTEGER)
FROM active_session
WHERE id = 1
ON CONFLICT(account_id) DO UPDATE SET
    username = excluded.username,
    access_token = excluded.access_token,
    last_used_at = excluded.last_used_at;

INSERT INTO meta (key, value)
SELECT
    'active_account_id',
    server_id || ':' || user_id
FROM active_session
WHERE id = 1
ON CONFLICT(key) DO UPDATE SET
    value = excluded.value;

DROP TABLE active_session;
