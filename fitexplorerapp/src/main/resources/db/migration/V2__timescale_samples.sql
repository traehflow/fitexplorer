CREATE EXTENSION IF NOT EXISTS timescaledb;

-- Lock the referenced table first to avoid a foreign-key deadlock during conversion.
-- Run with import/sync writers stopped; migrate_data moves existing rows into chunks.
LOCK TABLE fitactivity IN SHARE ROW EXCLUSIVE MODE;

-- Garmin FIT timestamps are integer seconds since 1989-12-31, not Unix milliseconds.
-- Keeping the integer values preserves existing imports and API responses.
SELECT create_hypertable('fitunit', by_range('timestamp', 604800::bigint),
                         if_not_exists => TRUE, migrate_data => TRUE);
