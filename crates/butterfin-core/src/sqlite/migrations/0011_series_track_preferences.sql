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
