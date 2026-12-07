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
    try (var prod = new SpringApplicationBuilder(EnrollCheckWebApp.class).run(prodArgs(url))) {
      var orgs = prod.getBean(org.enrollcheck.core.store.OrganizationStore.class);
      assertThat(orgs.all()).as("no demo organization in prod").isEmpty();
      assertThat(prod.getBeansOfType(SeedData.class)).isEmpty();
      assertThat(prod.getBean(org.enrollcheck.core.store.UserStore.class).anyPlatformAdmin()).isTrue();

      // DR-08: behind a TLS proxy (X-Forwarded-Proto: https) the session cookie is Secure, HttpOnly and
      // SameSite=Strict, and responses carry HSTS and the Content Security Policy.
      String base = "http://127.0.0.1:" + port(prod);
      var http = HttpClient.newHttpClient();
      var login = http.send(HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
          .header("Content-Type", "application/json").header("X-Forwarded-Proto", "https")
          .header("X-Forwarded-Host", "enrollcheck.example.org")
          .POST(HttpRequest.BodyPublishers.ofString(
              "{\"email\":\"root@example.org\",\"password\":\"root-password-123\"}")).build(),
          HttpResponse.BodyHandlers.ofString());
      assertThat(login.statusCode()).isEqualTo(200);
      String sessionCookie = login.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("SESSION="))
          .findFirst().orElseThrow();
      assertThat(sessionCookie).contains("Secure").contains("HttpOnly").contains("SameSite=Strict");
      assertThat(login.headers().firstValue("Strict-Transport-Security")).hasValueSatisfying(
          v -> assertThat(v).contains("max-age=31536000"));
      assertThat(login.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(
          v -> assertThat(v).contains("default-src 'self'").contains("script-src 'self'")
              .contains("frame-ancestors 'none'"));
      // Without the proxy's header the request isn't HTTPS, so no HSTS is promised.
      var plain = http.send(HttpRequest.newBuilder(URI.create(base + "/api/me")).build(),
          HttpResponse.BodyHandlers.ofString());
      assertThat(plain.headers().firstValue("Strict-Transport-Security")).isEmpty();

      // The client address is the right-most X-Forwarded-For entry that isn't a trusted proxy: what a client wrote
      // into the header itself (the left-most value) is ignored. Here the trusted proxy is this loopback peer.
      assertThat(probe(http, base, "6.6.6.6, 203.0.113.9")).isEqualTo("203.0.113.9 https");
    }

    // A peer that is not a trusted proxy can't set the client address or claim HTTPS.
    try (var untrusted = new SpringApplicationBuilder(EnrollCheckWebApp.class).run(prodArgs(url,
        // what SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES sets from the environment
        "--server.tomcat.remoteip.internal-proxies=10\\.9\\.9\\.9"))) {
      String base = "http://127.0.0.1:" + port(untrusted);
      var http = HttpClient.newHttpClient();
      assertThat(probe(http, base, "203.0.113.9")).isEqualTo("127.0.0.1 http");
      var spoofed = http.send(HttpRequest.newBuilder(URI.create(base + "/api/me")).header("X-Forwarded-Proto", "https")
          .build(), HttpResponse.BodyHandlers.ofString());
      assertThat(spoofed.headers().firstValue("Strict-Transport-Security")).isEmpty();
    }
  }

  private static String[] prodArgs(String url, String... extra) {
    var args = new java.util.ArrayList<>(java.util.List.of(
        "--spring.profiles.active=prod", "--server.port=0", "--enrollcheck.web.llm=fake",
        "--enrollcheck.web.knowledge=memory",
        "--POSTGRES_URL=" + url, "--POSTGRES_USER=enrollcheck_app", "--POSTGRES_PASSWORD=app-test-only",
        "--POSTGRES_MIGRATION_USER=" + pg.getUsername(), "--POSTGRES_MIGRATION_PASSWORD=" + pg.getPassword(),
        "--ENROLLCHECK_DATA_DIR=" + data, "--ENROLLCHECK_LLM_MODEL=model-under-test",
        "--ANTHROPIC_API_KEY=not-a-real-key", "--ENROLLCHECK_ADMIN_EMAIL=root@example.org",
        "--ENROLLCHECK_ENCRYPTION_KEY=" + SystemServicesConfigTest.freshKey(),
        "--ENROLLCHECK_SIGN_IN_KEY=sign-in-key-for-this-test-only",
        "--ENROLLCHECK_ADMIN_PASSWORD=root-password-123", "--ENROLLCHECK_SEED_PASSWORD=seed-password-123"));
    args.addAll(java.util.List.of(extra));
    return args.toArray(String[]::new);
  }

  /** The client address and scheme the server settled on for a request carrying this X-Forwarded-For (and -Proto). */
  private static String probe(HttpClient http, String base, String forwardedFor) throws Exception {
    return http.send(HttpRequest.newBuilder(URI.create(base + "/test-only/remote-address"))
        .header("X-Forwarded-For", forwardedFor).header("X-Forwarded-Proto", "https").build(),
        HttpResponse.BodyHandlers.ofString()).body();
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
      assertThat(second.getBean(org.enrollcheck.core.store.OrganizationStore.class).all()).hasSize(2);
    }
  }

  /**
   * DR-11 on PostgreSQL: a document request waiting when the app stops is still there after a restart, with its
   * original request time, and an approval then runs it once (one outbox entry) and finishes the packet.
   */
  @Test
  void pendingApprovalSurvivesRestart() throws Exception {
    org.enrollcheck.core.store.OrgId orgId;
    String packetId;
    org.enrollcheck.core.approval.PendingApproval before;
    try (var first = app()) {
      var users = first.getBean(org.enrollcheck.core.store.UserStore.class);
      var repo = first.getBean(PacketRepository.class);
      orgId = users.findByEmail("staff@example.org").orElseThrow().orgId();
      var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
      packetId = first.getBean(PacketService.class).create(orgId, "library-card",
          java.util.Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org"),
          java.util.Map.of("application_form.md", "application_form"),
          java.util.List.of(new PacketService.Upload("application_form.md", java.nio.file.Files.readAllBytes(form))))
          .packetId();
      var until = java.time.Instant.now().plusSeconds(30);
      while (repo.find(orgId, packetId).orElseThrow().status() != PacketStatus.NEEDS_APPROVAL
          && java.time.Instant.now().isBefore(until)) {
        Thread.sleep(100);
      }
      assertThat(repo.find(orgId, packetId).orElseThrow().status()).isEqualTo(PacketStatus.NEEDS_APPROVAL);
      before = repo.approvals(orgId, packetId).get(0);
      assertThat(before.state()).isEqualTo(org.enrollcheck.core.approval.PendingApproval.State.OPEN);
    }

    try (var second = app()) {
      var repo = second.getBean(PacketRepository.class);
      var users = second.getBean(org.enrollcheck.core.store.UserStore.class);
      assertThat(repo.find(orgId, packetId).orElseThrow().status()).isEqualTo(PacketStatus.NEEDS_APPROVAL);
      var row = repo.approval(orgId, before.actionId()).orElseThrow();
      assertThat(row.state()).isEqualTo(org.enrollcheck.core.approval.PendingApproval.State.OPEN);
      assertThat(row.createdAt()).isEqualTo(before.createdAt());

      String userId = users.findByEmail("staff@example.org").orElseThrow().userId().toString();
      var reply = second.getBean(ReviewService.class).decide(orgId, before.actionId(),
              org.enrollcheck.core.approval.Decision.approved("staff").byUser(userId),
              org.enrollcheck.core.store.Role.STAFF)
          .toCompletableFuture().get(20, java.util.concurrent.TimeUnit.SECONDS);
      assertThat(reply).isInstanceOf(org.enrollcheck.core.actors.ApprovalActor.Accepted.class);
      var until = java.time.Instant.now().plusSeconds(30);
      while (repo.find(orgId, packetId).orElseThrow().status() != PacketStatus.DONE
          && java.time.Instant.now().isBefore(until)) {
        Thread.sleep(100);
      }
      assertThat(repo.find(orgId, packetId).orElseThrow().status()).isEqualTo(PacketStatus.DONE);
      assertThat(repo.approval(orgId, before.actionId()).orElseThrow().state())
          .isEqualTo(org.enrollcheck.core.approval.PendingApproval.State.EXECUTED);
      var outbox = second.getBean(org.enrollcheck.core.store.OutboxStore.class);
      assertThat(outbox.find(orgId, before.actionId())).isPresent();
      var events = second.getBean(org.enrollcheck.core.store.AuditStore.class).events(orgId, before.sessionId());
      assertThat(org.enrollcheck.core.report.ApprovalAudit.violations(events)).isEmpty();
      assertThat(events).filteredOn(e -> e.eventType() == org.enrollcheck.core.model.EventType.ACTION_EXECUTED)
          .hasSize(1);
    }
  }

  /**
   * M1-b on PostgreSQL: a packet of one organization goes through review; its packet row, report, audit log (with
   * provider and model on LLM calls) and files are stored under that organization, and another organization sees
   * none of it.
   */
  @Test
  void aReviewIsStoredUnderItsOrganization() throws Exception {
    try (var ctx = app()) {
      var users = ctx.getBean(org.enrollcheck.core.store.UserStore.class);
      var orgs = ctx.getBean(org.enrollcheck.core.store.OrganizationStore.class);
      var service = ctx.getBean(PacketService.class);
      var repo = ctx.getBean(PacketRepository.class);
      var orgId = users.findByEmail("staff@example.org").orElseThrow().orgId();
      var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
      var created = service.create(orgId, "library-card",
          java.util.Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org"),
          java.util.Map.of("application_form.md", "application_form"),
          java.util.List.of(new PacketService.Upload("application_form.md", java.nio.file.Files.readAllBytes(form))));
      var until = java.time.Instant.now().plusSeconds(30);
      StoredPacket p = repo.find(orgId, created.packetId()).orElseThrow();
      while (p.status() == PacketStatus.REVIEWING && java.time.Instant.now().isBefore(until)) {
        Thread.sleep(100);
        p = repo.find(orgId, created.packetId()).orElseThrow();
      }
      assertThat(p.status()).isIn(PacketStatus.NEEDS_APPROVAL, PacketStatus.DONE);
      var events = repo.events(orgId, p);
      assertThat(events).isNotEmpty();
      assertThat(events).filteredOn(e -> e.eventType() == org.enrollcheck.core.model.EventType.LLM_REQUEST)
          .allSatisfy(e -> assertThat(e.payload()).containsKeys("provider", "model"));
      assertThat(repo.documentBytes(orgId, p.packetId(), "d1")).isPresent();
      assertThat(data.resolve(orgId.toString()).resolve("packets").resolve(p.packetId())).isDirectory();

      var other = orgs.create("Elsewhere").orgId();
      assertThat(repo.find(other, p.packetId())).isEmpty();
      assertThat(repo.packets(other)).isEmpty();
      assertThat(repo.documentBytes(other, p.packetId(), "d1")).isEmpty();
      assertThat(ctx.getBean(org.enrollcheck.core.store.AuditStore.class).events(other, p.sessionId())).isEmpty();
    }
  }
}
