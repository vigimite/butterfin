CREATE TABLE IF NOT EXISTS library_view_preferences (
    server_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    library_id TEXT NOT NULL,
    payload_json TEXT NOT NULL,
    PRIMARY KEY (server_id, user_id, library_id)
);
