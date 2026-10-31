package com.vsoft.fitexplorer.test.integration;

import org.flywaydb.core.Flyway;
import com.vsoft.fitexplorer.jpl.entity.FitActivity;
import com.vsoft.fitexplorer.jpl.entity.FitUnit;
import com.vsoft.fitexplorer.jpl.entity.UserData;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class TimescaleMigrationTest {
    @Container
    static PostgreSQLContainer<?> database = new PostgreSQLContainer<>(
            DockerImageName.parse("timescale/timescaledb:2.17.2-pg14")
                    .asCompatibleSubstituteFor("postgres"));

    @Test
    void migratesExistingSamplesAndPreservesConstraintsAndHeatmap() throws Exception {
        var flyway = Flyway.configure().dataSource(database.getJdbcUrl(),
                database.getUsername(), database.getPassword());
        flyway.target("1").load().migrate();
        try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                database.getUsername(), database.getPassword());
             var sql = connection.createStatement()) {
            sql.execute("INSERT INTO fitactivity(id, starttime) VALUES (nextval('fitactivity_id_seq'), 1000000000)");
            sql.execute("INSERT INTO fitunit(fitactivity_id, timestamp, latitude, longitude) "
                    + "VALUES (1, 1000000000, 42.5, 23.5), (1, 1001000000, 42.5, 23.5)");
            flyway.target("latest").load().migrate();
            // Re-running migrations must be safe.
            flyway.target("latest").load().migrate();
            try (var rows = sql.executeQuery("SELECT num_chunks FROM timescaledb_information.hypertables "
                    + "WHERE hypertable_name = 'fitunit'")) {
                assertTrue(rows.next());
                assertTrue(rows.getInt(1) >= 2);
            }
            try (var rows = sql.executeQuery("SELECT count(*) FROM fitunit")) {
                assertTrue(rows.next());
                assertEquals(2, rows.getInt(1));
            }
            sql.execute("INSERT INTO fitunit(fitactivity_id, timestamp) VALUES (1, 1002000000)");
            assertThrows(java.sql.SQLException.class, () -> sql.execute(
                    "INSERT INTO fitunit(fitactivity_id, timestamp) VALUES (1, 1002000000)"));
            assertThrows(java.sql.SQLException.class, () -> sql.execute(
                    "INSERT INTO fitunit(fitactivity_id, timestamp) VALUES (999, 1002000000)"));
            try (var rows = sql.executeQuery("SELECT count FROM heatmap")) {
                assertTrue(rows.next());
                assertEquals(2, rows.getLong(1));
            }
            // Validate the migration schema against the actual ORM mappings and write through Hibernate.
            var configuration = new Configuration()
                    .addAnnotatedClass(UserData.class)
                    .addAnnotatedClass(FitActivity.class)
                    .addAnnotatedClass(FitUnit.class)
                    .setProperty("hibernate.connection.url", database.getJdbcUrl())
                    .setProperty("hibernate.connection.username", database.getUsername())
                    .setProperty("hibernate.connection.password", database.getPassword())
                    .setProperty("hibernate.hbm2ddl.auto", "validate");
            try (var factory = configuration.buildSessionFactory(); var session = factory.openSession()) {
                var transaction = session.beginTransaction();
                var activity = new FitActivity();
                activity.setStartTime(1003000000L);
                session.persist(activity);
                var sample = new FitUnit();
                sample.setFitActivity(activity);
                sample.setTimestamp(1003000000L);
                sample.setHeartRate((short) 125);
                session.persist(sample);
                transaction.commit();
                session.clear();
                assertEquals(125, session.createQuery(
                        "select u.heartRate from FitUnit u where u.timestamp = 1003000000", Short.class)
                        .getSingleResult().intValue());
            }
            try (var rollback = getClass().getResourceAsStream("/db/rollback/V2__timescale_samples.sql")) {
                assertNotNull(rollback);
                sql.execute(new String(rollback.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
            try (var rows = sql.executeQuery("SELECT count(*) FROM timescaledb_information.hypertables "
                    + "WHERE hypertable_name = 'fitunit'")) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
            try (var rows = sql.executeQuery("SELECT count(*) FROM fitunit")) {
                assertTrue(rows.next());
                assertEquals(4, rows.getInt(1));
            }
            // A later re-upgrade must still preserve samples.
            flyway.target("latest").outOfOrder(true).load().migrate();
            try (var rows = sql.executeQuery("SELECT count(*) FROM timescaledb_information.hypertables "
                    + "WHERE hypertable_name = 'fitunit'")) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
            }
        }
    }
}
