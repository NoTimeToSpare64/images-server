package com.example.imageserver;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a real MySQL 8.0 in Docker for the tests. Spring Boot connects the
 * datasource to it automatically ({@link ServiceConnection}); Flyway runs the
 * migrations, so the tests also verify the migrations themselves.
 * Requires Docker (Desktop) to be running.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        return new MySQLContainer(DockerImageName.parse("mysql:8.0"));
    }
}
