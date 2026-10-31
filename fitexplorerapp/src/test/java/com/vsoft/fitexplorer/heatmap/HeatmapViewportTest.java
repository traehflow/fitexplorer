package com.vsoft.fitexplorer.heatmap;

import com.vsoft.fitexplorer.dto.HeatmapViewport;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class HeatmapViewportTest {
    @Test void rejectsInvalidBoundsAndZoom() {
        assertThrows(ResponseStatusException.class, () -> new HeatmapViewport(Double.NaN, 1, 0, 1, 10));
        assertThrows(ResponseStatusException.class, () -> new HeatmapViewport(2, 1, 0, 1, 10));
        assertThrows(ResponseStatusException.class, () -> new HeatmapViewport(-91, 1, 0, 1, 10));
        assertThrows(ResponseStatusException.class, () -> new HeatmapViewport(0, 1, -181, 1, 10));
        assertThrows(ResponseStatusException.class, () -> new HeatmapViewport(0, 1, 0, 1, 23));
        assertThrows(ResponseStatusException.class, () -> new HeatmapViewport(0, 1, 1, 1, 10));
    }
    @Test void closeViewsHaveFinerDetailAndWorldViewsHaveBoundedCells() {
        var coarse = new HeatmapViewport(42.6, 42.7, 23.3, 23.4, 12);
        var fine = new HeatmapViewport(42.6, 42.7, 23.3, 23.4, 17);
        assertTrue(fine.cellSize() < coarse.cellSize());
        var world = new HeatmapViewport(-90, 90, -180, 180, 22);
        assertTrue(360 / world.cellSize() <= 192);
    }
    @Test void validatesSpotAndWrapsSearchBounds() {
        assertThrows(ResponseStatusException.class, () -> new com.vsoft.fitexplorer.dto.HeatmapSpot(Double.NaN,0,50,0));
        assertThrows(ResponseStatusException.class, () -> new com.vsoft.fitexplorer.dto.HeatmapSpot(0,0,1000,0));
        assertThrows(ResponseStatusException.class, () -> new com.vsoft.fitexplorer.dto.HeatmapSpot(0,0,50,-1));
        var bounds = new com.vsoft.fitexplorer.dto.HeatmapSpot(0,179.9999,50,0).bounds();
        assertTrue(bounds.west() > bounds.east());
        var polar = new com.vsoft.fitexplorer.dto.HeatmapSpot(90,0,50,0).bounds();
        assertEquals(-180,polar.west());
        assertEquals(180,polar.east());
    }

    @Test void supportsDatelineCrossing() {
        var viewport = new HeatmapViewport(-1, 1, 179, -179, 10);
        assertEquals(2, viewport.longitudeSpan());
    }
}
