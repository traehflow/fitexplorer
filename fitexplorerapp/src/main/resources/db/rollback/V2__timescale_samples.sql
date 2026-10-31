-- Manual rollback only. Stop all writers and back up first.
-- Requires enough disk space for a second copy of fitunit and its indexes.
BEGIN;
LOCK TABLE fitactivity IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE fitunit IN ACCESS EXCLUSIVE MODE;
CREATE TABLE fitunit_regular (LIKE fitunit INCLUDING ALL);
INSERT INTO fitunit_regular SELECT * FROM fitunit;
ALTER TABLE fitunit_regular ADD FOREIGN KEY (fitactivity_id) REFERENCES fitactivity(id);
ALTER TABLE fitunit RENAME TO fitunit_timescale_backup;
ALTER TABLE fitunit_regular RENAME TO fitunit;
-- Rebind the view to the replacement table before dropping the hypertable.
CREATE OR REPLACE VIEW heatmap AS
SELECT floor(latitude * 1000::double precision) / 1000::double precision AS latitude,
       floor(longitude * 1000::double precision) / 1000::double precision AS longitude,
       count(*) AS count
FROM fitunit
WHERE latitude IS NOT NULL AND longitude IS NOT NULL
GROUP BY floor(latitude * 1000::double precision), floor(longitude * 1000::double precision);
DROP TABLE fitunit_timescale_backup;
DELETE FROM flyway_schema_history WHERE version = '2';
COMMIT;
