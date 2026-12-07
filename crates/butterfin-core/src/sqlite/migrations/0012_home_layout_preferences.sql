CREATE TABLE home_layout_preferences (
    account_id TEXT PRIMARY KEY REFERENCES accounts(account_id) ON DELETE CASCADE,
    layout_json TEXT NOT NULL,
    updated_at INTEGER NOT NULL
);
