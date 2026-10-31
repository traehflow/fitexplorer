package com.vsoft.fitexplorer.dto;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Geographic bounds; west > east denotes a viewport crossing the dateline. */
public record HeatmapViewport(double south, double north, double west, double east, int zoom) {
    public HeatmapViewport {
        if (!Double.isFinite(south) || !Double.isFinite(north)
                || !Double.isFinite(west) || !Double.isFinite(east)
                || south < -90 || north > 90 || south >= north
                || west < -180 || west > 180 || east < -180 || east > 180 || west == east
                || (west == 180 && east == -180)
                || zoom < 0 || zoom > 22) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid heatmap bounds or zoom (0–22)");
        }
    }

    public double longitudeSpan() {
        return east > west ? east - west : 360 + east - west;
    }

    public double cellSize() {
        // About six screen pixels per cell, with a bounded response even for huge viewports.
        double zoomCell = 360.0 / (256 * Math.pow(2, zoom)) * 6;
        return Math.max(zoomCell, Math.max(north - south, longitudeSpan()) / 192);
    }
}
