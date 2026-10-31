CREATE INDEX IF NOT EXISTS idx_activity_owner_external_id ON fitactivity (userdata_id, activityid);
CREATE INDEX IF NOT EXISTS idx_activity_owner_source_file ON fitactivity (userdata_id, originalfile);
