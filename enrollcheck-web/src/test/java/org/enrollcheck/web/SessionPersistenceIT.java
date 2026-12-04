package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DR-03, DS-01 on PostgreSQL: the app migrates a fresh database at start, sessions live in the database, and a user
 * signed in before a restart is still signed in after it. The local profile seeds the organization (DR-18).
 */
@Tag("integration")
class SessionPersistenceIT {

  static PostgreSQLContainer pg;

  @TempDir static Path data;

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer("postgres:17.7");
    pg.start();
    try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
      c.createStatement().execute("create role enrollcheck_app login password 'app-test-only'");
      c.createStatement().execute("grant usage on schema public to enrollcheck_app");
    }
  }

  @AfterAll
  static void stop() {
    if (pg != null) {
      pg.stop();
    }
  }

  private static ConfigurableApplicationContext app() {
    return new SpringApplicationBuilder(EnrollCheckWebApp.class).run(
        "--spring.profiles.active=local", "--server.port=0", "--enrollcheck.web.data-dir=" + data,
        "--POSTGRES_URL=" + pg.getJdbcUrl(), "--POSTGRES_USER=enrollcheck_app", "--POSTGRES_PASSWORD=app-test-only",
        "--POSTGRES_MIGRATION_USER=" + pg.getUsername(), "--POSTGRES_MIGRATION_PASSWORD=" + pg.getPassword(),
        "--ENROLLCHECK_ADMIN_EMAIL=root@example.org", "--ENROLLCHECK_ADMIN_PASSWORD=root-password-123",
        "--ENROLLCHECK_SEED_PASSWORD=seed-password-123");
  }

  /** DR-01, DR-18: prod on PostgreSQL starts with every variable set, and seeds nothing. */
  @Test
  void prodStartsWithNoDemoData() throws Exception {
    try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
      c.createStatement().execute("create database prodcheck owner " + pg.getUsername());
    }
    String url = pg.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/prodcheck$1");
    try (Connection c = DriverManager.getConnection(url, pg.getUsername(), pg.getPassword())) {
      c.createStatement().execute("grant usage on schema public to enrollcheck_app");
    }
    try (var prod = new SpringApplicationBuilder(EnrollCheckWebApp.class).run(
        "--spring.profiles.active=prod", "--server.port=0", "--enrollcheck.web.llm=fake",
        "--POSTGRES_URL=" + url, "--POSTGRES_USER=enrollcheck_app", "--POSTGRES_PASSWORD=app-test-only",
        "--POSTGRES_MIGRATION_USER=" + pg.getUsername(), "--POSTGRES_MIGRATION_PASSWORD=" + pg.getPassword(),
        "--ENROLLCHECK_DATA_DIR=" + data, "--ENROLLCHECK_LLM_MODEL=model-under-test",
        "--ANTHROPIC_API_KEY=not-a-real-key", "--ENROLLCHECK_ADMIN_EMAIL=root@example.org",
        "--ENROLLCHECK_ADMIN_PASSWORD=root-password-123", "--ENROLLCHECK_SEED_PASSWORD=seed-password-123")) {
      var orgs = prod.getBean(org.enrollcheck.core.store.OrganizationStore.class);
      assertThat(orgs.all()).as("no demo organization in prod").isEmpty();
      assertThat(prod.getBeansOfType(SeedData.class)).isEmpty();
      assertThat(prod.getBean(org.enrollcheck.core.store.UserStore.class).anyPlatformAdmin()).isTrue();
    }
  }

  private static int port(ConfigurableApplicationContext ctx) {
    return Integer.parseInt(ctx.getEnvironment().getProperty("local.server.port"));
  }

  @Test
  void signedInSurvivesRestart() throws Exception {
    var cookies = new CookieManager();
    var client = HttpClient.newBuilder().cookieHandler(cookies).build();

    String firstName;
    try (var first = app()) {
      int port = port(first);
      var login = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/login"))
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(
              "{\"email\":\"staff@example.org\",\"password\":\"seed-password-123\"}")).build(),
          HttpResponse.BodyHandlers.ofString());
      assertThat(login.statusCode()).isEqualTo(200);
      firstName = Json.mapper().readTree(login.body()).get("name").asText();
      assertThat(cookies.getCookieStore().getCookies()).anySatisfy(c -> assertThat(c.getName()).isEqualTo("SESSION"));
    }

    // A new app instance on the same database: the seed doesn't run twice, and the session is still there.
    try (var second = app()) {
      int port = port(second);
      // The cookie was stored for the first port; send it to the new one.
      String session = cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("SESSION"))
          .findFirst().orElseThrow().getValue();
      var me = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/me"))
          .header("Cookie", "SESSION=" + session).build(), HttpResponse.BodyHandlers.ofString());
      assertThat(me.statusCode()).isEqualTo(200);
      var body = Json.mapper().readTree(me.body());
      assertThat(body.get("name").asText()).isEqualTo(firstName);
      assertThat(body.get("organization").get("name").asText()).isEqualTo("Demo organization");
      assertThat(second.getBean(org.enrollcheck.core.store.OrganizationStore.class).all()).hasSize(1);
    }
  }
}
