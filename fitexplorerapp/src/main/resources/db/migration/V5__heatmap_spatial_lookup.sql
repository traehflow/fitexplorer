-- Bounds are applied to raw coordinates before zoom-dependent aggregation.
CREATE INDEX IF NOT EXISTS idx_fitunit_heatmap_bounds
    ON fitunit (latitude, longitude) INCLUDE (fitactivity_id)
    WHERE latitude IS NOT NULL AND longitude IS NOT NULL;
