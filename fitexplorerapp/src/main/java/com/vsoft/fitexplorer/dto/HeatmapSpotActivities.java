package com.vsoft.fitexplorer.dto;

import com.vsoft.fitexplorer.jpl.entity.FitActivityType;
import java.util.List;

public record HeatmapSpotActivities(List<Activity> activities, boolean hasMore) {
    public record Activity(int id, String name, FitActivityType type, long startTime) {}
}
