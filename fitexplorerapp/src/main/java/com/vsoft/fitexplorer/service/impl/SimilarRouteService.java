package com.vsoft.fitexplorer.service.impl;

import com.vsoft.fitexplorer.jpl.FitRepository;
import com.vsoft.fitexplorer.jpl.entity.FitActivity;
import com.vsoft.fitexplorer.jpl.entity.FitActivityType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class SimilarRouteService {
    private static final int MAX_CANDIDATE_ACTIVITIES = 200;
    private static final int MAX_POINTS_PER_ROUTE = 240;
    private static final int MAX_RETURNED_ROUTES = 20;
    private static final double DISTANCE_TOLERANCE = 0.25;
    private static final double POINT_MATCH_METERS = 100;
    private static final int MIN_SIMILARITY_PERCENT = 70;
    private static final long GARMIN_EPOCH_OFFSET_SECONDS = 631_065_600L;
    private static final double EARTH_RADIUS_METERS = 6_371_000;

    private final FitRepository fitRepository;

    public SimilarRouteService(FitRepository fitRepository) {
        this.fitRepository = fitRepository;
    }

    public record SimilarRoute(int activityId, String name, String startedAt, double distanceMeters,
                               int similarityPercent, double performanceValue) {}

    public record SimilarRouteAnalysis(String activityType, String performanceMetric,
                                       int similarActivityCount, SimilarRoute bestPerformance,
                                       List<SimilarRoute> routes) {}

    private record GeoPoint(double latitude, double longitude) {}
    private record ProjectedPoint(double x, double y) {}

    @Transactional(readOnly = true)
    public SimilarRouteAnalysis findSimilarRoutes(int activityId, int userId) {
        FitActivity activity = fitRepository.findActivityForMcp(activityId, userId);
        if (activity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Activity not found");
        }
        FitActivityType type = activity.getFitActivityType();
        boolean paceMetric = isPaceType(type);
        String metric = paceMetric ? "PACE_SECONDS_PER_KILOMETER" : "SPEED_METERS_PER_SECOND";
        double targetDistance = positive(activity.getDistance()) ? activity.getDistance() : 0;
        if (type == null || targetDistance <= 0) {
            return new SimilarRouteAnalysis(type == null ? "OTHER" : type.name(), metric, 0, null, List.of());
        }

        double minDistance = targetDistance * (1 - DISTANCE_TOLERANCE);
        double maxDistance = targetDistance * (1 + DISTANCE_TOLERANCE);
        List<FitActivity> candidates = fitRepository.findRouteCandidates(userId, type,
                minDistance, maxDistance, MAX_CANDIDATE_ACTIVITIES);
        List<Integer> candidateIds = candidates.stream().map(FitActivity::getId).toList();
        Map<Integer, List<GeoPoint>> routesByActivity = loadRoutes(candidateIds);
        List<GeoPoint> reference = routesByActivity.get(activityId);
        if (reference == null || reference.size() < 2) {
            return new SimilarRouteAnalysis(type.name(), metric, 0, null, List.of());
        }

        List<SimilarRoute> matches = new ArrayList<>();
        for (FitActivity candidate : candidates) {
            if (candidate.getId() == activityId) continue;
            List<GeoPoint> route = routesByActivity.get(candidate.getId());
            Double performance = performanceValue(candidate, paceMetric);
            if (route == null || route.size() < 2 || performance == null) continue;
            int similarity = similarityPercent(reference, route);
            if (similarity >= MIN_SIMILARITY_PERCENT) {
                matches.add(new SimilarRoute(candidate.getId(), candidate.getActivityName(), startTime(candidate),
                        candidate.getDistance(), similarity, performance));
            }
        }
        Comparator<SimilarRoute> order = Comparator.comparingDouble(SimilarRoute::performanceValue);
        if (!paceMetric) order = order.reversed();
        List<SimilarRoute> ranked = matches.stream().sorted(order).toList();
        return new SimilarRouteAnalysis(type.name(), metric, ranked.size(),
                ranked.isEmpty() ? null : ranked.get(0), ranked.stream().limit(MAX_RETURNED_ROUTES).toList());
    }

    private Map<Integer, List<GeoPoint>> loadRoutes(List<Integer> activityIds) {
        Map<Integer, List<GeoPoint>> routes = new HashMap<>();
        for (Object[] row : fitRepository.loadSampledRoutePoints(activityIds, MAX_POINTS_PER_ROUTE)) {
            int id = ((Number) row[0]).intValue();
            double latitude = ((Number) row[2]).doubleValue();
            double longitude = ((Number) row[3]).doubleValue();
            if (Double.isFinite(latitude) && Double.isFinite(longitude)
                    && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180) {
                routes.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new GeoPoint(latitude, longitude));
            }
        }
        return routes;
    }

    private static int similarityPercent(List<GeoPoint> first, List<GeoPoint> second) {
        double referenceLatitude = (first.stream().mapToDouble(GeoPoint::latitude).average().orElse(0)
                + second.stream().mapToDouble(GeoPoint::latitude).average().orElse(0)) / 2;
        double longitudeScale = Math.cos(Math.toRadians(referenceLatitude));
        List<ProjectedPoint> a = project(first, longitudeScale);
        List<ProjectedPoint> b = project(second, longitudeScale);
        double aCovered = coverage(a, b);
        double bCovered = coverage(b, a);
        return (int) Math.round((aCovered + bCovered) * 50);
    }

    private static List<ProjectedPoint> project(List<GeoPoint> points, double longitudeScale) {
        return points.stream().map(point -> new ProjectedPoint(
                EARTH_RADIUS_METERS * Math.toRadians(point.longitude()) * longitudeScale,
                EARTH_RADIUS_METERS * Math.toRadians(point.latitude()))).toList();
    }

    private static double coverage(List<ProjectedPoint> source, List<ProjectedPoint> route) {
        int covered = 0;
        double limitSquared = POINT_MATCH_METERS * POINT_MATCH_METERS;
        for (ProjectedPoint point : source) {
            double nearestSquared = Double.POSITIVE_INFINITY;
            if (route.size() == 1) {
                nearestSquared = distanceSquared(point, route.get(0));
            } else {
                for (int index = 1; index < route.size(); index++) {
                    nearestSquared = Math.min(nearestSquared,
                            distanceToSegmentSquared(point, route.get(index - 1), route.get(index)));
                    if (nearestSquared <= limitSquared) break;
                }
            }
            if (nearestSquared <= limitSquared) covered++;
        }
        return (double) covered / source.size();
    }

    private static double distanceToSegmentSquared(ProjectedPoint point, ProjectedPoint start, ProjectedPoint end) {
        double dx = end.x() - start.x();
        double dy = end.y() - start.y();
        double lengthSquared = dx * dx + dy * dy;
        if (lengthSquared == 0) return distanceSquared(point, start);
        double fraction = Math.max(0, Math.min(1,
                ((point.x() - start.x()) * dx + (point.y() - start.y()) * dy) / lengthSquared));
        return distanceSquared(point, new ProjectedPoint(start.x() + fraction * dx, start.y() + fraction * dy));
    }

    private static double distanceSquared(ProjectedPoint first, ProjectedPoint second) {
        double dx = first.x() - second.x();
        double dy = first.y() - second.y();
        return dx * dx + dy * dy;
    }

    private static Double performanceValue(FitActivity activity, boolean paceMetric) {
        double distance = activity.getDistance() == null ? 0 : activity.getDistance();
        if (distance <= 0) return null;
        if (paceMetric) {
            Double duration = positive(activity.getMovingDuration())
                    ? activity.getMovingDuration() : activity.getDuration();
            return positive(duration) ? duration * 1000 / distance : null;
        }
        Double movingDuration = activity.getMovingDuration();
        return positive(movingDuration) ? distance / movingDuration : null;
    }

    private static boolean isPaceType(FitActivityType type) {
        return type == FitActivityType.RUNNING || type == FitActivityType.WALKING || type == FitActivityType.HIKING;
    }

    private static boolean positive(Double value) {
        return value != null && Double.isFinite(value) && value > 0;
    }

    private static String startTime(FitActivity activity) {
        if (activity.getStartTimeLocal() != null) return activity.getStartTimeLocal().toInstant().toString();
        return Instant.ofEpochSecond(activity.getStartTime() + GARMIN_EPOCH_OFFSET_SECONDS).toString();
    }
}
