package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** DR-04 on PostgreSQL: readiness is UP with the database and fails once it is down; liveness stays UP. */
@Tag("integration")
class HealthIT {

  @TempDir Path data;

  private static int status(HttpClient http, String url) throws Exception {
    return http.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.discarding())
        .statusCode();
  }

  @Test
  void readinessFailsWhenDatabaseDown() throws Exception {
    var pg = new PostgreSQLContainer("postgres:17.7");
    pg.start();
    try {
      try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
        c.createStatement().execute("create role enrollcheck_app login password 'app-test-only'");
        c.createStatement().execute("grant usage on schema public to enrollcheck_app");
      }
      try (var app = new SpringApplicationBuilder(EnrollCheckWebApp.class).run(
          "--spring.profiles.active=local", "--server.port=0", "--enrollcheck.web.data-dir=" + data,
          "--POSTGRES_URL=" + pg.getJdbcUrl(), "--POSTGRES_USER=enrollcheck_app", "--POSTGRES_PASSWORD=app-test-only",
          "--POSTGRES_MIGRATION_USER=" + pg.getUsername(), "--POSTGRES_MIGRATION_PASSWORD=" + pg.getPassword(),
          "--POSTGRES_CONNECTION_TIMEOUT_SECONDS=2", "--NEO4J_URI=", "--ENROLLCHECK_ADMIN_EMAIL=root@example.org",
          "--ENROLLCHECK_ADMIN_PASSWORD=root-password-123", "--ENROLLCHECK_SEED_PASSWORD=")) {
        String base = "http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port");
        var http = HttpClient.newHttpClient();
        assertThat(status(http, base + "/actuator/health/readiness")).isEqualTo(200);

        pg.stop();

        assertThat(status(http, base + "/actuator/health/readiness")).isEqualTo(503);
        assertThat(status(http, base + "/actuator/health/liveness")).as("the process still runs").isEqualTo(200);
      }
    } finally {
      pg.stop();
    }
  }
}
