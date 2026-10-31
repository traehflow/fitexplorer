package com.vsoft.fitexplorer.dto;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record HeatmapSpot(double latitude, double longitude, double radius, int offset) {
    public HeatmapSpot {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude) || !Double.isFinite(radius)
                || latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180
                || radius < 10 || radius > 250 || offset < 0 || offset > 1000000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid spot, radius (10–250 meters), or offset");
        }
    }

    public HeatmapViewport bounds() {
        double latitudeDelta = Math.toDegrees(radius / 6371000);
        double longitudeDelta = Math.abs(latitude) + latitudeDelta >= 90 ? 180
                : Math.toDegrees(Math.asin(Math.min(1, Math.sin(radius / 6371000) / Math.cos(Math.toRadians(latitude)))));
        return new HeatmapViewport(Math.max(-90, latitude - latitudeDelta), Math.min(90, latitude + latitudeDelta),
                longitudeDelta >= 180 ? -180 : wrap(longitude - longitudeDelta),
                longitudeDelta >= 180 ? 180 : wrap(longitude + longitudeDelta), 19);
    }

    private static double wrap(double longitude) {
        return ((longitude + 180) % 360 + 360) % 360 - 180;
    }
}
