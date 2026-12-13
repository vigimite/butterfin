CREATE TABLE IF NOT EXISTS downloads (
    download_id TEXT PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES accounts(account_id) ON DELETE CASCADE,
    item_id TEXT NOT NULL,
    media_source_id TEXT NOT NULL,
    media_kind TEXT NOT NULL,
    series_id TEXT,
    series_name TEXT,
    season_id TEXT,
    season_number INTEGER,
    episode_number INTEGER,
    title TEXT NOT NULL,
    subtitle_json TEXT,
    quality_preset TEXT NOT NULL,
    audio_stream_index INTEGER,
    burn_in_subtitle_index INTEGER,
    status TEXT NOT NULL,
    failure_reason TEXT,
    queue_position INTEGER NOT NULL DEFAULT 0,
    bytes_downloaded INTEGER NOT NULL DEFAULT 0,
    estimated_total_bytes INTEGER,
    etag TEXT,
    media_rel_path TEXT,
    has_poster INTEGER NOT NULL DEFAULT 0,
    metadata_json TEXT NOT NULL,
    resume_position_ms INTEGER NOT NULL DEFAULT 0,
    is_played INTEGER NOT NULL DEFAULT 0,
    created_at_ms INTEGER NOT NULL,
    updated_at_ms INTEGER NOT NULL,
    UNIQUE(account_id, item_id),
    CHECK (status = 'failed' OR failure_reason IS NULL)
);

CREATE INDEX IF NOT EXISTS idx_downloads_account_queue
    ON downloads(account_id, status, queue_position, created_at_ms);

CREATE INDEX IF NOT EXISTS idx_downloads_account_series
    ON downloads(account_id, series_id, season_number, episode_number);

CREATE TABLE IF NOT EXISTS pending_playback_reports (
    account_id TEXT NOT NULL REFERENCES accounts(account_id) ON DELETE CASCADE,
    item_id TEXT NOT NULL,
    position_ms INTEGER NOT NULL,
    is_played INTEGER NOT NULL,
    recorded_at_ms INTEGER NOT NULL,
    revision INTEGER NOT NULL DEFAULT 1,
    PRIMARY KEY (account_id, item_id)
);
