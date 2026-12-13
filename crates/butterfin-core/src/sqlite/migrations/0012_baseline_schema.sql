CREATE TABLE IF NOT EXISTS meta (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS servers (
    server_id TEXT PRIMARY KEY,
    server_url TEXT NOT NULL,
    server_name TEXT NOT NULL,
    last_used_at INTEGER NOT NULL,
    local_url TEXT,
    remote_url TEXT
);

CREATE TABLE IF NOT EXISTS accounts (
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

CREATE TABLE IF NOT EXISTS home_cache (
    cache_key TEXT PRIMARY KEY,
    payload_json TEXT NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS library_view_preferences (
    server_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    library_id TEXT NOT NULL,
    payload_json TEXT NOT NULL,
    PRIMARY KEY (server_id, user_id, library_id)
);

CREATE TABLE IF NOT EXISTS series_track_preferences (
    account_id TEXT NOT NULL REFERENCES accounts(account_id) ON DELETE CASCADE,
    series_id TEXT NOT NULL,
    audio_language TEXT,
    subtitle_mode TEXT NOT NULL DEFAULT 'none',
    subtitle_language TEXT,
    subtitle_forced INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (account_id, series_id)
);

CREATE TABLE IF NOT EXISTS home_layout_preferences (
    account_id TEXT PRIMARY KEY REFERENCES accounts(account_id) ON DELETE CASCADE,
    layout_json TEXT NOT NULL,
    updated_at INTEGER NOT NULL
);
