package com.vsoft.fitexplorer.jpl;

import com.vsoft.fitexplorer.dto.HeatmapPoint;
import com.vsoft.fitexplorer.dto.HeatmapSpot;
import com.vsoft.fitexplorer.dto.HeatmapSpotActivities;
import com.vsoft.fitexplorer.dto.HeatmapViewport;

import com.vsoft.fitexplorer.Roles;
import com.vsoft.fitexplorer.UserProfile;
import com.vsoft.fitexplorer.jpl.entity.FitActivity;
import com.vsoft.fitexplorer.jpl.entity.FitActivityType;
import com.vsoft.fitexplorer.jpl.entity.FitUnit;
import com.vsoft.fitexplorer.jpl.entity.UserData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.security.access.annotation.Secured;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
public class FitRepository {

    private static final Logger hibernateLogger = LoggerFactory.getLogger("org.hibernate");

    @Autowired
    UserProfile userProfile;

    @Autowired
    private Environment environment;


    @Transactional
    public FitUnit save(FitUnit fitUnit) {

        Session session = entityManager.unwrap(Session.class);
        SessionFactory sessionFactory = session.getSessionFactory();
        if (sessionFactory instanceof SessionFactoryImplementor) {
            SessionFactoryImplementor sessionFactoryImpl = (SessionFactoryImplementor) sessionFactory;

            // Access advanced configuration options

            Integer batchSize = sessionFactoryImpl.getSessionFactoryOptions().getJdbcBatchSize();
            //System.out.println("JDBC Batch Size: " + batchSize);

            String batchSizeInt = environment.getProperty("hibernate.jdbc.batch_size");
            //System.out.println("Batch Size: " + batchSizeInt);

            String dialectName = sessionFactoryImpl.getJdbcServices().getDialect().getClass().getName();
            //System.out.println("Database Dialect: " + dialectName);
/*
            System.out.println("Order inserts enabled: " + sessionFactoryImpl.getSessionFactoryOptions()
                    .isOrderInsertsEnabled());
            System.out.println("Order updates enabled: " + sessionFactoryImpl.getSessionFactoryOptions()
                    .isOrderUpdatesEnabled());
*/

        } else {
            System.out.println("SessionFactory is not an instance of SessionFactoryImplementor.");
        }


        entityManager.merge(fitUnit);
        return fitUnit;
    }

    @Transactional
    public void save(List<FitUnit> fitUnits) {

        Session session = entityManager.unwrap(Session.class);
        SessionFactory sessionFactory = session.getSessionFactory();
        if (sessionFactory instanceof SessionFactoryImplementor) {
            SessionFactoryImplementor sessionFactoryImpl = (SessionFactoryImplementor) sessionFactory;

            // Access advanced configuration options

            if (hibernateLogger.isDebugEnabled() || hibernateLogger.isTraceEnabled()) {
                Integer batchSize = sessionFactoryImpl.getSessionFactoryOptions().getJdbcBatchSize();
                System.out.println("JDBC Batch Size: " + batchSize);

                String batchSizeInt = environment.getProperty("hibernate.jdbc.batch_size");
                System.out.println("Batch Size: " + batchSizeInt);

                String dialectName = sessionFactoryImpl.getJdbcServices().getDialect().getClass().getName();
                System.out.println("Database Dialect: " + dialectName);

                System.out.println("Order inserts enabled: " + sessionFactoryImpl.getSessionFactoryOptions()
                        .isOrderInsertsEnabled());
                System.out.println("Order updates enabled: " + sessionFactoryImpl.getSessionFactoryOptions()
                      .isOrderUpdatesEnabled());

            }

        } else {
            System.out.println("SessionFactory is not an instance of SessionFactoryImplementor.");
        }


        for(FitUnit f : fitUnits) {
            entityManager.persist(f);
        }
        entityManager.flush();
        entityManager.clear();
    }

    @Transactional
    public FitActivity save(FitActivity fitActivity) {
        entityManager.persist(fitActivity);
        return fitActivity;
    }

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional
    public UserData loadUser(String username) {
        TypedQuery<UserData> query = entityManager.createQuery(
                "SELECT e FROM UserData e WHERE e.username = :username", UserData.class
        );

        query.setParameter("username", username);

        var result = query.getResultList();
        if(result.isEmpty()) {
            return null;
        } else {
            return query.getResultList().get(0);
        }
    }

    @Transactional
    public UserData save(UserData userData) {
        entityManager.persist(userData);
        return userData;
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public HeatmapSpotActivities loadSpotActivities(HeatmapSpot spot, int userId) {
        var bounds = spot.bounds();
        String longitudeFilter = bounds.west() < bounds.east()
                ? "u.longitude BETWEEN :west AND :east"
                : "(u.longitude >= :west OR u.longitude <= :east)";
        // Bounding-box filtering uses the coordinate index; the spherical distance
        // then excludes the corners. DISTINCT prevents repeat samples duplicating activities.
        List<FitActivity> activities = entityManager.createNativeQuery("""
                SELECT a.* FROM fitactivity a
                JOIN (SELECT DISTINCT u.fitactivity_id FROM fitunit u
                      WHERE u.latitude BETWEEN :south AND :north
                        AND u.longitude BETWEEN -180 AND 180 AND %s
                        AND power(sin(radians(u.latitude - :latitude) / 2), 2)
                          + cos(radians(:latitude)) * cos(radians(u.latitude))
                          * power(sin(radians(u.longitude - :longitude) / 2), 2) <= :distance)
                    nearby ON nearby.fitactivity_id = a.id
                WHERE a.userdata_id = :userId
                ORDER BY a.starttime DESC, a.id DESC
                """.formatted(longitudeFilter), FitActivity.class)
                .setParameter("south", bounds.south()).setParameter("north", bounds.north())
                .setParameter("west", bounds.west()).setParameter("east", bounds.east())
                .setParameter("latitude", spot.latitude()).setParameter("longitude", spot.longitude())
                .setParameter("distance", Math.pow(Math.sin(spot.radius() / (2 * 6371000)), 2))
                .setParameter("userId", userId).setFirstResult(spot.offset()).setMaxResults(51).getResultList();
        return new HeatmapSpotActivities(activities.stream().limit(50).map(activity ->
                new HeatmapSpotActivities.Activity(activity.getId(), activity.getActivityName(),
                        activity.getFitActivityType(), activity.getStartTime())).toList(), activities.size() > 50);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<HeatmapPoint> loadRegionalHeatmap(HeatmapViewport viewport, int userId) {
        String longitudeFilter = viewport.west() < viewport.east()
                ? "u.longitude BETWEEN :west AND :east"
                : "(u.longitude >= :west OR u.longitude <= :east)";
        List<?> rows = entityManager.createNativeQuery("""
                SELECT avg(u.latitude), avg(u.longitude), count(*)
                FROM fitunit u JOIN fitactivity a ON a.id = u.fitactivity_id
                WHERE a.userdata_id = :userId
                  AND u.latitude BETWEEN :south AND :north
                  AND u.longitude BETWEEN -180 AND 180
                  AND %s
                GROUP BY floor(u.latitude / :cell), floor(u.longitude / :cell)
                """.formatted(longitudeFilter))
                .setParameter("userId", userId)
                .setParameter("south", viewport.south()).setParameter("north", viewport.north())
                .setParameter("west", viewport.west()).setParameter("east", viewport.east())
                .setParameter("cell", viewport.cellSize())
                .getResultList();
        return rows.stream().map(row -> {
            Object[] point = (Object[]) row;
            return new HeatmapPoint(((Number) point[0]).doubleValue(),
                    ((Number) point[1]).doubleValue(), ((Number) point[2]).longValue());
        }).toList();
    }

    @Transactional
    public Map<Pair<Double, Double>, Long> loadHeatMap(UserData userData) {
        List result = entityManager.createNativeQuery("select latitude, longitude, count from heatmap").getResultList();
        Map<Pair<Double, Double>, Long> map = new HashMap<Pair<Double, Double>, Long>();

        for (var r : result) {
            Object[] item = (Object[])r;
            map.put( new ImmutablePair<Double, Double>((Double)item[0], (Double)item[1]), (Long) item[2]);
        }
        return map;
    }

    @Secured({Roles.ROLE_PREFIX + Roles.TRAINEE, Roles.ROLE_PREFIX + Roles.ADMIN})
    @Transactional
    public List<FitActivity> listFitActivities() {
        TypedQuery<FitActivity> query = entityManager.createQuery(
                "SELECT e FROM FitActivity e order by e.startTime", FitActivity.class
        );

        var result = query.getResultList();
        if(result.isEmpty()) {
            return null;
        } else {
            return query.getResultList();
        }
    }

    @Secured({Roles.ROLE_PREFIX + Roles.TRAINEE, Roles.ROLE_PREFIX + Roles.ADMIN})
    @Transactional
    public List<FitActivity> listFitActivities(int userId) {
        TypedQuery<FitActivity> query = entityManager.createQuery(
                """
                       SELECT e FROM FitActivity e 
                       WHERE e.userData.id = :userId 
                       ORDER BY e.startTime
                   """, FitActivity.class
        );
        query.setParameter("userId", userId);

        var result = query.getResultList();
        if(result.isEmpty()) {
            return null;
        } else {
            return query.getResultList();
        }
    }

    @Secured({Roles.ROLE_PREFIX + Roles.TRAINEE, Roles.ROLE_PREFIX + Roles.ADMIN})
    @Transactional
    public Set<String> listFitActivitiesIDs() {
        TypedQuery<String> query = entityManager.createQuery(
                "SELECT e.activityId FROM FitActivity e order by e.id", String.class
        );

        var result = query.getResultList();
        if(result.isEmpty()) {
            return null;
        } else {
            return Set.copyOf(query.getResultList());
        }
    }

    @Secured({Roles.ROLE_PREFIX + Roles.TRAINEE, Roles.ROLE_PREFIX + Roles.ADMIN})
    @Transactional
    public Set<String> listFitActivitiesIDs(int userId) {
        TypedQuery<String> query = entityManager.createQuery(
                """
                   SELECT e.activityId
                   FROM FitActivity e
                   WHERE e.userData.id = :userId
                   ORDER by e.id
                  """, String.class
        );
        query.setParameter("userId", userId);
        var result = query.getResultList();
        if(result.isEmpty()) {
            return null;
        } else {
            return Set.copyOf(query.getResultList());
        }
    }


    @Secured({Roles.ROLE_PREFIX + Roles.TRAINEE, Roles.ROLE_PREFIX + Roles.ADMIN})
    @Transactional
    public FitActivity listFitActivity(int id, int userId) {
        TypedQuery<FitActivity> query = entityManager.createQuery(
                "SELECT e FROM FitActivity e where e.id = :id and e.userData.id = :userId", FitActivity.class
        );

        query.setParameter("id", id);
        query.setParameter("userId", userId);

        var result = query.getResultList();
        if(result.isEmpty()) {
            return null;
        } else {
            var list = query.getResultList().get(0).getFitUnitList();
            return query.getResultList().get(0);
        }
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<FitActivity> listActivitiesForMcp(int userId, FitActivityType type, int offset, int limit) {
        return listActivitiesForMcp(userId, type, offset, limit, null, null);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<FitActivity> listActivitiesForMcp(int userId, FitActivityType type, int offset, int limit,
                                                  java.util.Date startAfter, java.util.Date startBefore) {
        String queryText = "SELECT a FROM FitActivity a WHERE a.userData.id = :userId";
        if (type != null) queryText += " AND a.fitActivityType = :type";
        if (startAfter != null) queryText += " AND a.startTimeLocal >= :startAfter";
        if (startBefore != null) queryText += " AND a.startTimeLocal < :startBefore";
        queryText += " ORDER BY a.startTime DESC, a.id DESC";
        var query = entityManager.createQuery(queryText, FitActivity.class).setParameter("userId", userId)
                .setFirstResult(offset).setMaxResults(limit);
        if (type != null) query.setParameter("type", type);
        if (startAfter != null) query.setParameter("startAfter", startAfter);
        if (startBefore != null) query.setParameter("startBefore", startBefore);
        return query.getResultList();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public long countActivitiesForMcp(int userId, FitActivityType type) {
        return countActivitiesForMcp(userId, type, null, null);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public long countActivitiesForMcp(int userId, FitActivityType type,
                                      java.util.Date startAfter, java.util.Date startBefore) {
        String queryText = "SELECT count(a) FROM FitActivity a WHERE a.userData.id = :userId";
        if (type != null) queryText += " AND a.fitActivityType = :type";
        if (startAfter != null) queryText += " AND a.startTimeLocal >= :startAfter";
        if (startBefore != null) queryText += " AND a.startTimeLocal < :startBefore";
        var query = entityManager.createQuery(queryText, Long.class).setParameter("userId", userId);
        if (type != null) query.setParameter("type", type);
        if (startAfter != null) query.setParameter("startAfter", startAfter);
        if (startBefore != null) query.setParameter("startBefore", startBefore);
        return query.getSingleResult();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Object[] summarizeActivitiesForMcp(int userId, FitActivityType type) {
        return summarizeActivitiesForMcp(userId, type, null, null);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Object[] summarizeActivitiesForMcp(int userId, FitActivityType type,
                                               java.util.Date startAfter, java.util.Date startBefore) {
        String queryText = "SELECT count(a), coalesce(sum(a.distance), 0), coalesce(sum(a.duration), 0), "
                + "coalesce(sum(a.movingDuration), 0), coalesce(sum(a.elevationGain), 0), "
                + "coalesce(sum(a.elevationLoss), 0) FROM FitActivity a WHERE a.userData.id = :userId";
        if (type != null) queryText += " AND a.fitActivityType = :type";
        if (startAfter != null) queryText += " AND a.startTimeLocal >= :startAfter";
        if (startBefore != null) queryText += " AND a.startTimeLocal < :startBefore";
        var query = entityManager.createQuery(queryText, Object[].class).setParameter("userId", userId);
        if (type != null) query.setParameter("type", type);
        if (startAfter != null) query.setParameter("startAfter", startAfter);
        if (startBefore != null) query.setParameter("startBefore", startBefore);
        return query.getSingleResult();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public FitActivity findActivityForMcp(int activityId, int userId) {
        var result = entityManager.createQuery("SELECT a FROM FitActivity a "
                        + "WHERE a.id = :activityId AND a.userData.id = :userId", FitActivity.class)
                .setParameter("activityId", activityId).setParameter("userId", userId).getResultList();
        return result.isEmpty() ? null : result.get(0);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<FitActivity> findRouteCandidates(int userId, FitActivityType type,
                                                  double minDistance, double maxDistance, int limit) {
        return entityManager.createQuery("SELECT a FROM FitActivity a "
                        + "WHERE a.userData.id = :userId AND a.fitActivityType = :type "
                        + "AND a.distance BETWEEN :minDistance AND :maxDistance "
                        + "ORDER BY abs(a.distance - :targetDistance), a.startTime DESC", FitActivity.class)
                .setParameter("userId", userId).setParameter("type", type)
                .setParameter("minDistance", minDistance).setParameter("maxDistance", maxDistance)
                .setParameter("targetDistance", (minDistance + maxDistance) / 2.0)
                .setMaxResults(limit).getResultList();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<Object[]> loadSampledRoutePoints(List<Integer> activityIds, int maxPointsPerRoute) {
        if (activityIds == null || activityIds.isEmpty()) return List.of();
        String placeholders = java.util.stream.IntStream.range(0, activityIds.size())
                .mapToObj(index -> ":activityId" + index)
                .collect(java.util.stream.Collectors.joining(", "));
        String sql = "WITH ranked AS ("
                + " SELECT fitactivity_id, timestamp, latitude, longitude,"
                + " row_number() OVER (PARTITION BY fitactivity_id ORDER BY timestamp) AS point_number,"
                + " count(*) OVER (PARTITION BY fitactivity_id) AS point_count"
                + " FROM fitunit WHERE fitactivity_id IN (" + placeholders + ")"
                + " AND latitude IS NOT NULL AND longitude IS NOT NULL"
                + ") SELECT fitactivity_id, timestamp, latitude, longitude FROM ranked"
                + " WHERE point_number = 1 OR point_number = point_count"
                + " OR mod(point_number - 1, greatest(1, CAST(ceil(CAST(point_count - 1 AS numeric)"
                + " / :sampleIntervals) AS bigint))) = 0"
                + " ORDER BY fitactivity_id, timestamp";
        var query = entityManager.createNativeQuery(sql)
                .setParameter("sampleIntervals", Math.max(1, maxPointsPerRoute - 1));
        for (int index = 0; index < activityIds.size(); index++) {
            query.setParameter("activityId" + index, activityIds.get(index));
        }
        return query.getResultList();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public long countTrackPointsForMcp(int activityId, int userId) {
        return entityManager.createQuery("SELECT count(u) FROM FitUnit u "
                        + "WHERE u.fitActivity.id = :activityId AND u.fitActivity.userData.id = :userId", Long.class)
                .setParameter("activityId", activityId).setParameter("userId", userId).getSingleResult();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<FitUnit> listTrackPointsForMcp(int activityId, int userId, int offset, int limit) {
        return entityManager.createQuery("SELECT u FROM FitUnit u "
                        + "WHERE u.fitActivity.id = :activityId AND u.fitActivity.userData.id = :userId "
                        + "ORDER BY u.timestamp", FitUnit.class)
                .setParameter("activityId", activityId).setParameter("userId", userId)
                .setFirstResult(offset).setMaxResults(limit).getResultList();
    }

    @Secured({Roles.ROLE_PREFIX + Roles.TRAINEE, Roles.ROLE_PREFIX + Roles.ADMIN})
    @Transactional
    public List<FitUnit> listFitActivityUnits(FitActivity fitActivity) {
        TypedQuery<FitUnit> query = entityManager.createQuery(
                "SELECT e FROM FitUnit e where e.fitActivity = :id", FitUnit.class
        );

        query.setParameter("id", fitActivity);


        var result = query.getResultList();
        if(result.isEmpty()) {
            return null;
        } else {
            return query.getResultList();
        }
    }

}
