package com.vsoft.fitexplorer.test.integration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.core.HazelcastInstance;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
public class HazelcastPostgresTest {

    private static PostgreSQLContainer<?> postgresContainer;
    private static GenericContainer<?> hazelcastContainer;
    private static HazelcastInstance hazelcastInstance;

    @BeforeAll
    static void setup() {
        // Start PostgreSQL TestContainer
        postgresContainer = new PostgreSQLContainer<>(DockerImageName.parse("postgres:15"))
                .withDatabaseName("testdb")
                .withUsername("user")
                .withPassword("password");
        postgresContainer.start();

        // Start Hazelcast TestContainer
        hazelcastContainer = new GenericContainer<>(DockerImageName.parse("hazelcast/hazelcast:5.3"))
                .withExposedPorts(5701);
        hazelcastContainer.start();

        // Configure Hazelcast Client to connect to the container
        String hazelcastHost = hazelcastContainer.getHost();
        Integer hazelcastPort = hazelcastContainer.getMappedPort(5701);

        ClientConfig clientConfig = new ClientConfig();
        clientConfig.getNetworkConfig().addAddress(hazelcastHost + ":" + hazelcastPort);

        hazelcastInstance = HazelcastClient.newHazelcastClient(clientConfig);
    }

    @AfterAll
    static void teardown() {
        if (hazelcastInstance != null) {
            hazelcastInstance.shutdown();
        }
        if (hazelcastContainer != null) {
            hazelcastContainer.stop();
        }
        if (postgresContainer != null) {
            postgresContainer.stop();
        }
    }

    @Test
    void testPostgresConnection() throws Exception {
        String jdbcUrl = postgresContainer.getJdbcUrl();
        String username = postgresContainer.getUsername();
        String password = postgresContainer.getPassword();

        try (Connection conn = DriverManager.getConnection(jdbcUrl, username, password);
             Statement stmt = conn.createStatement()) {

            stmt.execute("CREATE TABLE IF NOT EXISTS users (id SERIAL PRIMARY KEY, name VARCHAR(255))");
            stmt.execute("INSERT INTO users (name) VALUES ('Alice')");

            ResultSet rs = stmt.executeQuery("SELECT name FROM users WHERE id = 1");
            if (rs.next()) {
                String name = rs.getString("name");
                assertEquals("Alice", name);
            }
        }
    }

    @Test
    void testHazelcastPutAndGet() {
        var map = hazelcastInstance.getMap("test-map");
        map.put("key1", "value1");
        map.put("somekey", "somevale");
        var future = map.getAsync("somekey");


                assertEquals("value1", map.get("key1"));
        try {
            future.whenComplete((x,y) -> {
                assertEquals("somevale", x);
                System.out.println(x);
                System.out.println(y);
            }).wait();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }


    }
}
