package com.vsoft.fitexplorer.service.impl;

import com.vsoft.fitexplorer.jpl.FitRepository;
import com.vsoft.fitexplorer.jpl.entity.FitActivity;
import com.vsoft.fitexplorer.jpl.entity.FitActivityType;
import com.vsoft.fitexplorer.jpl.entity.FitUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Locale;

@Service
public class McpActivityService {
    private static final long GARMIN_EPOCH_OFFSET_SECONDS = 631_065_600L;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_TRACK_PAGE_SIZE = 500;
    private static final int MAX_OFFSET = 100_000;
    private static final long MAX_FILTER_EPOCH_SECONDS = 4_102_444_800L;

    private final FitRepository fitRepository;

    public McpActivityService(FitRepository fitRepository) {
        this.fitRepository = fitRepository;
    }

    public record ActivitySummary(int id, String name, String type, String startTime,
                                  Double distanceMeters, Double durationSeconds,
                                  Double movingDurationSeconds, Double averageSpeedMetersPerSecond,
                                  Double maximumSpeedMetersPerSecond, Double averagePaceSecondsPerKilometer,
                                  Double elevationGainMeters, Double elevationLossMeters) {}

    public record ActivityPage(List<ActivitySummary> activities, long total, int offset,
                               int limit, boolean hasMore) {}

    public record TrackPoint(long timestampEpochSeconds, String timestamp,
                             Double latitude, Double longitude, Float altitudeMeters,
                             Float distanceMeters, Short heartRateBpm, Byte temperatureCelsius) {}

    public record TrackPage(int activityId, long totalPoints, int offset, int limit,
                            boolean hasMore, List<TrackPoint> points) {}

    public record TrainingSummary(String activityType, long activityCount,
                                  double totalDistanceMeters, double totalDurationSeconds,
                                  double totalMovingDurationSeconds, double totalElevationGainMeters,
                                  double totalElevationLossMeters) {}

    @Transactional(readOnly = true)
    public ActivityPage listActivities(int userId, String activityType, int offset, int limit) {
        return listActivities(userId, activityType, offset, limit, null, null);
    }

    @Transactional(readOnly = true)
    public ActivityPage listActivities(int userId, String activityType, int offset, int limit,
                                       Long startAfterEpochSeconds, Long startBeforeEpochSeconds) {
        validatePage(offset, limit, MAX_PAGE_SIZE);
        FitActivityType type = parseType(activityType);
        Date startAfter = filterDate(startAfterEpochSeconds);
        Date startBefore = filterDate(startBeforeEpochSeconds);
        validateDateRange(startAfterEpochSeconds, startBeforeEpochSeconds);
        List<FitActivity> rows = fitRepository.listActivitiesForMcp(userId, type, offset, limit + 1,
                startAfter, startBefore);
        boolean hasMore = rows.size() > limit;
        List<ActivitySummary> activities = rows.stream().limit(limit).map(this::toSummary).toList();
        return new ActivityPage(activities, fitRepository.countActivitiesForMcp(userId, type, startAfter, startBefore),
                offset, limit, hasMore);
    }

    @Transactional(readOnly = true)
    public ActivitySummary getActivity(int userId, int activityId) {
        if (activityId < 1) throw new IllegalArgumentException("activityId must be a positive integer");
        FitActivity activity = fitRepository.findActivityForMcp(activityId, userId);
        if (activity == null) throw new IllegalArgumentException("Activity not found");
        return toSummary(activity);
    }

    @Transactional(readOnly = true)
    public TrackPage getTrack(int userId, int activityId, int offset, int limit) {
        if (activityId < 1) throw new IllegalArgumentException("activityId must be a positive integer");
        validatePage(offset, limit, MAX_TRACK_PAGE_SIZE);
        if (fitRepository.findActivityForMcp(activityId, userId) == null) {
            throw new IllegalArgumentException("Activity not found");
        }
        long total = fitRepository.countTrackPointsForMcp(activityId, userId);
        List<TrackPoint> points = fitRepository.listTrackPointsForMcp(activityId, userId, offset, limit)
                .stream().map(this::toTrackPoint).toList();
        return new TrackPage(activityId, total, offset, limit, offset + points.size() < total, points);
    }

    @Transactional(readOnly = true)
    public TrainingSummary trainingSummary(int userId, String activityType) {
        return trainingSummary(userId, activityType, null, null);
    }

    @Transactional(readOnly = true)
    public TrainingSummary trainingSummary(int userId, String activityType,
                                           Long startAfterEpochSeconds, Long startBeforeEpochSeconds) {
        FitActivityType type = parseType(activityType);
        Date startAfter = filterDate(startAfterEpochSeconds);
        Date startBefore = filterDate(startBeforeEpochSeconds);
        validateDateRange(startAfterEpochSeconds, startBeforeEpochSeconds);
        Object[] values = fitRepository.summarizeActivitiesForMcp(userId, type, startAfter, startBefore);
        return new TrainingSummary(type == null ? "ALL" : type.name(), ((Number) values[0]).longValue(),
                number(values[1]), number(values[2]), number(values[3]), number(values[4]), number(values[5]));
    }

    private ActivitySummary toSummary(FitActivity activity) {
        Double distance = activity.getDistance();
        Double duration = activity.getMovingDuration() != null
                ? activity.getMovingDuration() : activity.getDuration();
        Double pace = distance != null && distance > 0 && duration != null && duration > 0
                ? duration * 1000.0 / distance : null;
        Date localStart = activity.getStartTimeLocal();
        String startTime = localStart == null ? null : localStart.toInstant().toString();
        return new ActivitySummary(activity.getId(), activity.getActivityName(),
                activity.getFitActivityType() == null ? "OTHER" : activity.getFitActivityType().name(),
                startTime, distance, activity.getDuration(), activity.getMovingDuration(),
                activity.getAverageSpeed(), activity.getMaxSpeed(), pace,
                activity.getElevationGain(), activity.getElevationLoss());
    }

    private TrackPoint toTrackPoint(FitUnit point) {
        long epochSeconds = point.getTimestamp() + GARMIN_EPOCH_OFFSET_SECONDS;
        return new TrackPoint(epochSeconds, Instant.ofEpochSecond(epochSeconds).toString(),
                point.getLatitude(), point.getLongitude(), point.getAltitude(), point.getDistance(),
                point.getHeartRate(), point.getTemperature());
    }

    private static FitActivityType parseType(String activityType) {
        if (activityType == null || activityType.isBlank() || "ALL".equalsIgnoreCase(activityType)) return null;
        try {
            return FitActivityType.valueOf(activityType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unsupported activityType. Use WALKING, RUNNING, CYCLING, "
                    + "SKI, SWIMMING, ROWING, HIKING, OTHER, KAYAKING, or E_BIKING");
        }
    }

    private static void validatePage(int offset, int limit, int maximumLimit) {
        if (offset < 0 || offset > MAX_OFFSET) throw new IllegalArgumentException("offset must be from 0 to 100000");
        if (limit < 1 || limit > maximumLimit) {
            throw new IllegalArgumentException("limit must be from 1 to " + maximumLimit);
        }
    }

    private static Date filterDate(Long epochSeconds) {
        if (epochSeconds == null) return null;
        if (epochSeconds < 0 || epochSeconds > MAX_FILTER_EPOCH_SECONDS) {
            throw new IllegalArgumentException("Date filters must be Unix epoch seconds between 1970 and 2100");
        }
        return Date.from(Instant.ofEpochSecond(epochSeconds));
    }

    private static void validateDateRange(Long startAfter, Long startBefore) {
        if (startAfter != null && startBefore != null && startAfter >= startBefore) {
            throw new IllegalArgumentException("startBefore must be later than startAfter");
        }
    }

    private static double number(Object value) {
        return ((Number) value).doubleValue();
    }
}
