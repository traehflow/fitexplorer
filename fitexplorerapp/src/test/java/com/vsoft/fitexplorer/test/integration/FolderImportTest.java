package com.vsoft.fitexplorer.test.integration;

import com.garmin.fit.DateTime;
import com.garmin.fit.FileEncoder;
import com.garmin.fit.RecordMesg;
import com.garmin.fit.SessionMesg;
import com.garmin.fit.Sport;
import com.vsoft.fitexplorer.jpl.FitRepository;
import com.vsoft.fitexplorer.jpl.UserRepository;
import com.vsoft.fitexplorer.jpl.entity.UserData;
import com.vsoft.fitexplorer.service.impl.ActivityService;
import com.vsoft.fitexplorer.service.impl.FitFileParserService;
import com.vsoft.fitexplorer.service.impl.FolderImportService;
import org.apache.commons.dbcp2.BasicDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class FolderImportTest {
    @Container static PostgreSQLContainer<?> database = new PostgreSQLContainer<>(
            DockerImageName.parse("timescale/timescaledb:2.17.2-pg14").asCompatibleSubstituteFor("postgres"));
    @TempDir Path folder;

    private void writeFit(Path file, long start, boolean duplicateTimestamp) {
        var encoder = new FileEncoder(file.toFile());
        var session = new SessionMesg();
        session.setSport(Sport.RUNNING);
        session.setStartTime(new DateTime(start));
        session.setTotalElapsedTime(502f);
        encoder.write(session);
        for (int i = 0; i < 502; i++) {
            var point = new RecordMesg();
            point.setTimestamp(new DateTime(duplicateTimestamp && i == 501 ? start : start + i));
            point.setHeartRate((short) 125);
            point.setPositionLat(100000);
            point.setPositionLong(200000);
            encoder.write(point);
        }
        encoder.close();
    }

    @Test void importsWithOwnershipBatchingDeduplicationAndPerFileRollback() throws Exception {
        writeFit(folder.resolve("001.fit"), 1000000000L, false);
        Files.copy(folder.resolve("001.fit"), folder.resolve("002.FIT"));
        writeFit(folder.resolve("003.fit"), 1001000000L, false);
        Files.writeString(folder.resolve("004.fit"), "not a FIT file");
        writeFit(folder.resolve("005.fit"), 1002000000L, true);
        Files.writeString(folder.resolve("ignored.txt"), "ignored");
        Files.createSymbolicLink(folder.resolve("symlink.fit"), folder.resolve("001.fit"));
        var dataSource = new BasicDataSource();
        dataSource.setUrl(database.getJdbcUrl());
        dataSource.setUsername(database.getUsername());
        dataSource.setPassword(database.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var factoryBean = new LocalSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("com.vsoft.fitexplorer.jpl.entity");
        factoryBean.afterPropertiesSet();
        try (var factory = factoryBean.getObject(); dataSource) {
            var manager = SharedEntityManagerCreator.createSharedEntityManager(factory);
            var users = new UserRepository();
            ReflectionTestUtils.setField(users, "entityManager", manager);
            var repository = new FitRepository();
            ReflectionTestUtils.setField(repository, "entityManager", manager);
            ReflectionTestUtils.setField(repository, "environment", new StandardEnvironment());
            var parser = new FitFileParserService();
            var activities = new ActivityService();
            ReflectionTestUtils.setField(activities, "fitRepository", repository);
            ReflectionTestUtils.setField(activities, "fitFileParserService", parser);
            var importer = new FolderImportService(folder.toString(), activities, parser, users,
                    new HibernateTransactionManager(factory));
            ReflectionTestUtils.setField(importer, "entityManager", manager);
            var user = new UserData(1, "admin", "hash", Set.of("ADMIN"));
            var invalidLimit = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> importer.importFolder(user, 0));
            assertEquals(400, invalidLimit.getStatusCode().value());
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> importer.importFolder(user, 1001));
            var missing = new FolderImportService(folder.resolve("missing").toString(), activities,
                    parser, users, new HibernateTransactionManager(factory));
            var unavailable = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> missing.importFolder(user, 100));
            assertEquals(503, unavailable.getStatusCode().value());
            var first = importer.importFolder(user, 1);
            assertEquals(1, first.imported());
            assertTrue(first.hasMore());
            var next = importer.importFolder(user, 10);
            assertEquals(1, next.imported());
            assertEquals(2, next.skipped());
            assertEquals(2, next.failed());
            assertFalse(next.hasMore());
            var retry = importer.importFolder(user, 10);
            assertEquals(0, retry.imported());
            assertEquals(3, retry.skipped());
            assertEquals(2, retry.failed());
            try (var connection = dataSource.getConnection(); var sql = connection.createStatement()) {
                try (var rows = sql.executeQuery("SELECT count(*), min(userdata_id) FROM fitactivity")) {
                    assertTrue(rows.next());
                    assertEquals(2, rows.getInt(1));
                    assertEquals(first.userId(), rows.getInt(2));
                }
                try (var rows = sql.executeQuery("SELECT count(*) FROM fitunit")) {
                    assertTrue(rows.next());
                    assertEquals(1004, rows.getInt(1));
                }
                try (var rows = sql.executeQuery("SELECT count(*) FROM activity_file_import")) {
                    assertTrue(rows.next());
                    assertEquals(2, rows.getInt(1));
                }
                // Simulate older imports without a content fingerprint.
                sql.execute("INSERT INTO fitactivity(id, starttime, userdata_id, activityid) VALUES "
                        + "(nextval('fitactivity_id_seq'), 1, " + first.userId() + ", '123456789')");
                try (var insert = connection.prepareStatement("INSERT INTO fitactivity(id, starttime, userdata_id, originalfile) "
                        + "VALUES (nextval('fitactivity_id_seq'), 2, ?, ?)")) {
                    insert.setInt(1, first.userId());
                    insert.setString(2, folder.resolve("path-match.fit").toString());
                    insert.executeUpdate();
                }
                sql.execute("INSERT INTO userdata(id, username) VALUES (nextval('userdata_id_seq'), 'other')");
                sql.execute("INSERT INTO fitactivity(id, starttime, userdata_id, activityid) "
                        + "SELECT nextval('fitactivity_id_seq'), 3, id, '987654321' FROM userdata WHERE username='other'");
            }
            Files.delete(folder.resolve("004.fit"));
            Files.delete(folder.resolve("005.fit"));
            writeFit(folder.resolve("123456789_ACTIVITY.fit"), 1003000000L, false);
            writeFit(folder.resolve("path-match.fit"), 1004000000L, false);
            writeFit(folder.resolve("987654321_ACTIVITY.fit"), 1005000000L, false);
            var legacy = importer.importFolder(user, 10);
            assertEquals(1, legacy.imported(), "Only another user's activity should be imported for this user");
            assertEquals(5, legacy.skipped());
            assertEquals(0, legacy.failed());
            assertTrue(legacy.files().stream().filter(file -> file.file().equals("123456789_ACTIVITY.fit"))
                    .allMatch(file -> file.activityId() != null && "skipped".equals(file.status())));
            try (var connection = dataSource.getConnection(); var sql = connection.createStatement();
                 var rows = sql.executeQuery("SELECT count(*) FROM fitactivity")) {
                assertTrue(rows.next());
                assertEquals(6, rows.getInt(1));
            }
        }
    }
}
