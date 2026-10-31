package com.vsoft.fitexplorer.heatmap;

import com.vsoft.fitexplorer.dto.HeatmapViewport;
import com.vsoft.fitexplorer.jpl.FitRepository;
import com.vsoft.fitexplorer.jpl.entity.*;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class RegionalHeatmapTest {
    @Container static PostgreSQLContainer<?> database = new PostgreSQLContainer<>(
            DockerImageName.parse("timescale/timescaledb:2.17.2-pg14").asCompatibleSubstituteFor("postgres"));
    static SessionFactory factory;
    @BeforeAll static void setup() throws Exception {
        Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword()).load().migrate();
        try (var connection = DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(), database.getPassword());
             var sql = connection.createStatement()) {
            sql.execute("INSERT INTO userdata(id, username) VALUES (1, 'one'), (2, 'two')");
            sql.execute("INSERT INTO fitactivity(id, starttime, userdata_id) VALUES (1, 1000000000, 1), (2, 1000000000, 2)");
            sql.execute("""
                    INSERT INTO fitunit(fitactivity_id, timestamp, latitude, longitude) VALUES
                    (1, 1000000000, 42.68011, 23.37011), (1, 1000000001, 42.68011, 23.37011),
                    (1, 1000000002, 42.68031, 23.37031), (1, 1000000003, 43.0, 24.0),
                    (1, 1000000004, null, null), (2, 1000000000, 42.68011, 23.37011),
                    (1, 1000000005, 0, 179.9), (1, 1000000006, 0, -179.9), (1, 1000000007, 0, 0)
                    """);
        }
        factory = new Configuration().addAnnotatedClass(UserData.class).addAnnotatedClass(FitActivity.class)
                .addAnnotatedClass(FitUnit.class).setProperty("hibernate.connection.url", database.getJdbcUrl())
                .setProperty("hibernate.connection.username", database.getUsername())
                .setProperty("hibernate.connection.password", database.getPassword())
                .setProperty("hibernate.hbm2ddl.auto", "validate").buildSessionFactory();
    }
    @AfterAll static void close() { if (factory != null) factory.close(); }
    @Test void filtersRegionAndOwnerAndPreservesWeightsAtFinerZoom() {
        try (var session = factory.openSession()) {
            var repository = new FitRepository();
            ReflectionTestUtils.setField(repository, "entityManager", session);
            var coarse = repository.loadRegionalHeatmap(new HeatmapViewport(42.67, 42.69, 23.36, 23.39, 10), 1);
            var fine = repository.loadRegionalHeatmap(new HeatmapViewport(42.67, 42.69, 23.36, 23.39, 18), 1);
            assertEquals(1, coarse.size());
            assertEquals(2, fine.size());
            assertEquals(3, coarse.stream().mapToLong(p -> p.weight()).sum());
            assertEquals(3, fine.stream().mapToLong(p -> p.weight()).sum());
            assertEquals(1, repository.loadRegionalHeatmap(new HeatmapViewport(42.67, 42.69, 23.36, 23.39, 18), 2)
                    .stream().mapToLong(p -> p.weight()).sum());
            assertTrue(repository.loadRegionalHeatmap(new HeatmapViewport(-2, -1, -2, -1, 10), 1).isEmpty());
        }
    }
    @Test void spotLookupDeduplicatesSamplesFiltersOwnerAndUsesCircularDistance() throws Exception {
        try (var session = factory.openSession()) {
            var transaction = session.beginTransaction();
            session.createNativeQuery("INSERT INTO fitactivity(id,starttime,userdata_id) VALUES (3,1000000001,1)").executeUpdate();
            session.createNativeQuery("INSERT INTO fitunit(fitactivity_id,timestamp,latitude,longitude) VALUES (3,1000000000,42.68051,23.37066)").executeUpdate();
            var repository = new FitRepository();
            ReflectionTestUtils.setField(repository, "entityManager", session);
            var spot = new com.vsoft.fitexplorer.dto.HeatmapSpot(42.68011,23.37011,50,0);
            var result = repository.loadSpotActivities(spot,1);
            assertEquals(1,result.activities().size());
            assertEquals(1,result.activities().get(0).id());
            assertFalse(result.hasMore());
            assertEquals(2,repository.loadSpotActivities(spot,2).activities().get(0).id());
            assertTrue(repository.loadSpotActivities(new com.vsoft.fitexplorer.dto.HeatmapSpot(-20,20,50,0),1).activities().isEmpty());
            assertTrue(repository.loadSpotActivities(new com.vsoft.fitexplorer.dto.HeatmapSpot(42.68011,23.37011,50,50),1).activities().isEmpty());
            transaction.rollback();
        }
    }

    @Test void spotLookupPagesAllActivitiesInStableOrder() {
        try (var session = factory.openSession()) {
            var transaction = session.beginTransaction();
            session.createNativeQuery("INSERT INTO fitactivity(id,starttime,userdata_id) SELECT n,1000000000,1 FROM generate_series(100,150) n").executeUpdate();
            session.createNativeQuery("INSERT INTO fitunit(fitactivity_id,timestamp,latitude,longitude) SELECT n,1000000000,42.68011,23.37011 FROM generate_series(100,150) n").executeUpdate();
            var repository = new FitRepository();
            ReflectionTestUtils.setField(repository, "entityManager", session);
            var first = repository.loadSpotActivities(new com.vsoft.fitexplorer.dto.HeatmapSpot(42.68011,23.37011,50,0),1);
            var second = repository.loadSpotActivities(new com.vsoft.fitexplorer.dto.HeatmapSpot(42.68011,23.37011,50,50),1);
            assertEquals(50, first.activities().size());
            assertTrue(first.hasMore());
            assertEquals(150, first.activities().get(0).id());
            assertEquals(2, second.activities().size());
            assertFalse(second.hasMore());
            assertEquals(100, second.activities().get(0).id());
            transaction.rollback();
        }
    }

    @Test void supportsDatelineCrossing() {
        try (var session = factory.openSession()) {
            var repository = new FitRepository();
            ReflectionTestUtils.setField(repository, "entityManager", session);
            var points = repository.loadRegionalHeatmap(new HeatmapViewport(-1, 1, 179, -179, 10), 1);
            assertEquals(2, points.size());
            assertEquals(2, points.stream().mapToLong(p -> p.weight()).sum());
            assertTrue(points.stream().allMatch(p -> Math.abs(p.longitude()) > 179));
        }
    }
}
