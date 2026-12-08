package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.knowledge.Chunker;
import org.enrollcheck.core.knowledge.CorpusIngestor;
import org.enrollcheck.core.knowledge.MiniLmEmbedder;
import org.enrollcheck.core.knowledge.Neo4jGraph;
import org.enrollcheck.core.llm.ModelConnection;
import org.enrollcheck.core.llm.ModelRole;
import org.enrollcheck.core.notify.Notice;
import org.enrollcheck.core.notify.Notifier;
import org.enrollcheck.core.offboarding.OffboardingJob;
import org.enrollcheck.core.offboarding.OffboardingStore;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.secrets.EncryptionService;
import org.enrollcheck.core.store.ModelConnectionStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrgModelConnection;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyStore;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.neo4j.Neo4jContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DR-16's acceptance, end to end on PostgreSQL, Neo4j and a data folder: two organizations with everything (users,
 * settings, reviewed packets and their files, marks, audit events, approval requests incl. an OPEN one, outbox
 * messages incl. a system notice, an encrypted model connection, READY and REMOVED policies with passages, ADD and
 * TIGHTEN requirement changes, sign-in sessions and attempts, graph nodes incl. an orphan policy chunk, a stray
 * temporary file). Deleting A leaves no row, node or file with A's id (the deletion's own record aside), and B's rows,
 * nodes and file hashes, and the shared regulation nodes, are exactly as before.
 */
@Tag("integration")
class OffboardingEndToEndIT {

  static PostgreSQLContainer pg;
  static Neo4jContainer neo4j;
  static Driver driver;
  static ConfigurableApplicationContext app;
  static String base;
  static final HttpClient http = HttpClient.newHttpClient();
  @TempDir static Path data;

  static final String REMIND = "enrollcheck.approval.remind-every";
  static final String NEO4J_PASSWORD = "test-only-neo4j";
  static final String FORM = "../plugin-stub/samples/missing-address/application_form.md";

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer("postgres:17.7");
    pg.start();
    try (Connection c = owner()) {
      c.createStatement().execute("create role enrollcheck_app login password 'app-test-only'");
      c.createStatement().execute("grant usage on schema public to enrollcheck_app");
    }
    neo4j = new Neo4jContainer("neo4j:5.26.32-community").withAdminPassword(NEO4J_PASSWORD);
    neo4j.start();
    driver = GraphDatabase.driver(neo4j.getBoltUrl(), AuthTokens.basic("neo4j", NEO4J_PASSWORD));
    // The shared regulations come from the ingest command, before the app starts (KR-05).
    new CorpusIngestor(new Neo4jGraph(driver), new MiniLmEmbedder(), new Chunker())
        .ingest(PluginRegistry.fromClasspath().find("library-card").orElseThrow());
    // No reminder may change B's OPEN request between the snapshot and the check (Akka reads system properties).
    System.setProperty(REMIND, "1h");
    com.typesafe.config.ConfigFactory.invalidateCaches();
    byte[] key = new byte[32];
    new SecureRandom().nextBytes(key);
    app = new SpringApplicationBuilder(EnrollCheckWebApp.class).run(
        "--spring.profiles.active=local", "--server.port=0", "--enrollcheck.web.data-dir=" + data,
        "--enrollcheck.web.llm=fake", "--enrollcheck.web.knowledge=neo4j",
        "--POSTGRES_URL=" + pg.getJdbcUrl(), "--POSTGRES_USER=enrollcheck_app", "--POSTGRES_PASSWORD=app-test-only",
        "--POSTGRES_MIGRATION_USER=" + pg.getUsername(), "--POSTGRES_MIGRATION_PASSWORD=" + pg.getPassword(),
        "--NEO4J_URI=" + neo4j.getBoltUrl(), "--NEO4J_USER=neo4j", "--NEO4J_PASSWORD=" + NEO4J_PASSWORD,
        "--ENROLLCHECK_ENCRYPTION_KEY=" + Base64.getEncoder().encodeToString(key),
        "--ENROLLCHECK_ADMIN_EMAIL=root@example.org", "--ENROLLCHECK_ADMIN_PASSWORD=root-password-123",
        "--ENROLLCHECK_SEED_PASSWORD=",
        "--enrollcheck.web.offboarding.poll-interval=200ms", "--enrollcheck.web.offboarding.retry-delay=100ms",
        "--enrollcheck.web.offboarding.settle-delay=1s");
    base = "http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port");
  }

  @AfterAll
  static void stop() {
    System.clearProperty(REMIND);
    com.typesafe.config.ConfigFactory.invalidateCaches();
    if (app != null) {
      app.close();
    }
    if (driver != null) {
      driver.close();
    }
    if (neo4j != null) {
      neo4j.stop();
    }
    if (pg != null) {
      pg.stop();
    }
  }

  static Connection owner() throws Exception {
    return DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
  }

  static <T> T bean(Class<T> type) {
    return app.getBean(type);
  }

  static void eventually(String what, BooleanSupplier condition) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(90));
    while (!condition.getAsBoolean()) {
      if (Instant.now().isAfter(until)) {
        throw new AssertionError("not reached: " + what);
      }
      Thread.sleep(100);
    }
  }

  static int login(String email, String password) throws Exception {
    return http.send(HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
        .build(), HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  /** One organization with a row, node and file in every place. */
  record Seeded(OrgId org, String name, String email, List<String> packets) {}

  static Seeded seed(String name, String email) throws Exception {
    var platform = bean(PlatformController.class);
    var view = platform.create(new PlatformController.NewOrganization(name,
        new PlatformController.FirstAdmin("Admin " + name, email, "long-password-123")));
    OrgId org = OrgId.of(view.orgId());
    UUID adminId = bean(UserStore.class).findByEmail(email).orElseThrow().userId();
    var orgs = bean(OrganizationStore.class);
    orgs.saveSettings(org, name, new OrganizationSettings("Sender " + name, "Contact", "contact@" + org + ".example",
        "America/New_York", Instant.now(), adminId));

    // Policies: one READY, one REMOVED (a tombstone), indexed into Neo4j by the policy indexer.
    var knowledge = bean(KnowledgeService.class);
    var policies = bean(PolicyStore.class);
    var kept = knowledge.upload(org, "Admin", "library-card", List.of(new KnowledgeService.Upload("kept.md",
        ("# Rules of " + name + "\nProof of a local address carries a stamp.").getBytes(StandardCharsets.UTF_8))))
        .get(0);
    var gone = knowledge.upload(org, "Admin", "library-card", List.of(new KnowledgeService.Upload("gone.md",
        "# Old rules\nVisitors sign in.".getBytes(StandardCharsets.UTF_8)))).get(0);
    eventually("policies READY", () -> policies.list(org).stream()
        .allMatch(d -> d.status() == PolicyDocument.Status.READY));
    knowledge.remove(org, gone.id().toString());
    eventually("policy REMOVED", () -> policies.find(org, gone.id()).orElseThrow().status()
        == PolicyDocument.Status.REMOVED);

    // Two reviewed packets (files, review runs, audit events, graph nodes, approval requests).
    var service = bean(PacketService.class);
    var repo = bean(PacketRepository.class);
    byte[] form = Files.readAllBytes(Path.of(FORM));
    List<String> ids = new ArrayList<>();
    for (int i = 0; i < 2; i++) {
      ids.add(service.create(org, "library-card", Map.of("applicantName", "Riley " + name, "residency", "local",
              "email", "r@example.org"), Map.of("application_form.md", "application_form"),
          List.of(new PacketService.Upload("application_form.md", form))).packetId());
    }
    for (String id : ids) {
      eventually("review of " + id, () -> Set.of(PacketStatus.NEEDS_APPROVAL, PacketStatus.DONE)
          .contains(repo.find(org, id).orElseThrow().status()));
    }
    // A mark, an approved and executed request (outbox), an OPEN one, and a system notice.
    repo.annotate(org, ids.get(0), new Annotation(Annotation.Kind.REVIEWED, "f-1", "Admin", Instant.now(), null));
    List<PendingApproval> first = repo.approvals(org, ids.get(0));
    assertThat(first).as("the sample's review asks for approval").isNotEmpty();
    assertThat(repo.approvals(org, ids.get(1))).allMatch(r -> r.state() == PendingApproval.State.OPEN);
    bean(ReviewService.class).decide(org, first.get(0).actionId(),
        Decision.approved("Admin " + name).byUser(adminId.toString()), Role.ORG_ADMIN).toCompletableFuture().get();
    eventually("outbox", () -> repo.approvals(org, ids.get(0)).get(0).state() == PendingApproval.State.EXECUTED);
    bean(Notifier.class).send(new Notice(org, "escalation:" + UUID.randomUUID(), "escalation", List.of(email),
        "A notice", "Open Approvals.", ids.get(1)));

    // An encrypted model connection (after the reviews, which would otherwise call it).
    var encryption = bean(EncryptionService.class);
    bean(ModelConnectionStore.class).save(new OrgModelConnection(UUID.randomUUID(), org, ModelRole.REVIEWER,
        ModelConnection.OPENAI_COMPATIBLE, "https://models.example.org/v1", "m",
        encryption.encrypt("sk-test-only", OrgModelConnection.keyContext(org, ModelRole.REVIEWER)),
        new ModelConnection.Capabilities(true, true, Set.of()), Instant.now(), Instant.now()));

    // ADD and TIGHTEN requirement changes citing the READY policy (seeded directly: the test is about deleting them).
    String chunk;
    try (Connection c = owner(); var ps = c.prepareStatement(
        "select chunk_id from policy_passages where document_id = ? order by seq limit 1")) {
      ps.setObject(1, kept.id());
      var rs = ps.executeQuery();
      rs.next();
      chunk = rs.getString(1);
      for (String kind : List.of("ADD", "TIGHTEN")) {
        try (var ins = c.prepareStatement(kind.equals("ADD")
            ? "insert into requirement_overrides (id, org_id, plugin_id, kind, requirement_id, description, "
                + "document_type, policy_document_id, policy_chunk_id, created_at) values (?, ?, 'library-card', "
                + "'ADD', 'ORG-1', 'A second proof', 'proof_of_address', ?, ?, now())"
            : "insert into requirement_overrides (id, org_id, plugin_id, kind, requirement_id, check_kind, "
                + "check_field, plugin_unit, unit, check_index, value, plugin_value, policy_document_id, "
                + "policy_chunk_id, created_at) values (?, ?, 'library-card', 'TIGHTEN', 'LC-02', 'expiry', "
                + "'issued', 'days', 'days', 0, 10, 30, ?, ?, now())")) {
          ins.setObject(1, UUID.randomUUID());
          ins.setObject(2, org.value());
          ins.setObject(3, kept.id());
          ins.setString(4, chunk);
          ins.executeUpdate();
        }
      }
    }

    // A sign-in session and attempts (one failed, one succeeded).
    assertThat(login(email, "wrong-password-1")).isEqualTo(401);
    assertThat(login(email, "long-password-123")).isEqualTo(200);

    // An orphan policy chunk (its document gone) and a stray temporary file.
    try (var s = driver.session()) {
      s.run("CREATE (:PolicyChunk {key: $org + '|policy:orphan#0', orgId: $org, documentId: 'orphan'})",
          Map.of("org", org.toString())).consume();
    }
    Path packetFolder = data.resolve(org.toString()).resolve("packets").resolve(ids.get(0));
    Files.createDirectories(packetFolder);
    Files.writeString(packetFolder.resolve(".put-123.tmp"), "half a file");
    return new Seeded(org, name, email, ids);
  }

  // ---- snapshots -----------------------------------------------------------------------------------------------

  static List<String> orgTables() throws Exception {
    List<String> out = new ArrayList<>();
    try (Connection c = owner(); var rs = c.createStatement().executeQuery("""
        select c.table_name from information_schema.columns c
        join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name
        where c.table_schema = 'public' and c.column_name = 'org_id' and t.table_type = 'BASE TABLE'
        order by 1""")) {
      while (rs.next()) {
        out.add(rs.getString(1));
      }
    }
    return out;
  }

  static List<String> baseTables() throws Exception {
    List<String> out = new ArrayList<>();
    try (Connection c = owner(); var rs = c.createStatement().executeQuery("select table_name from "
        + "information_schema.tables where table_schema = 'public' and table_type = 'BASE TABLE' order by 1")) {
      while (rs.next()) {
        out.add(rs.getString(1));
      }
    }
    return out;
  }

  static List<String> rows(String sql, Object... args) throws Exception {
    List<String> out = new ArrayList<>();
    try (Connection c = owner(); var ps = c.prepareStatement(sql)) {
      for (int i = 0; i < args.length; i++) {
        ps.setObject(i + 1, args[i]);
      }
      var rs = ps.executeQuery();
      while (rs.next()) {
        out.add(rs.getString(1));
      }
    }
    return out;
  }

  /** Every row of the organization, in full, per place; its sessions and sign-in attempts too. */
  static Map<String, List<String>> dbRows(Seeded s) throws Exception {
    Map<String, List<String>> out = new TreeMap<>();
    for (String t : orgTables()) {
      if (!t.equals("org_offboardings")) {
        out.put(t, rows("select x::text from " + t + " x where org_id = ? order by id", s.org().value()));
      }
    }
    out.put("organizations", rows("select x::text from organizations x where id = ?", s.org().value()));
    out.put("spring_session", rows("select x::text from spring_session x where lower(principal_name) = ? "
        + "order by primary_id", s.email()));
    out.put("spring_session_attributes", rows("select a::text from spring_session_attributes a join spring_session x "
        + "on x.primary_id = a.session_primary_id where lower(x.principal_name) = ? order by 1", s.email()));
    out.put("sign_in_attempts", rows("select x::text from sign_in_attempts x where account_key = ? order by id",
        bean(SignInLimiter.class).accountKey(s.email())));
    return out;
  }

  static List<String> nodes(OrgId org) {
    try (var s = driver.session()) {
      return s.run("""
          MATCH (n {orgId: $org})
          OPTIONAL MATCH (n)-[r]-()
          WITH n, count(r) AS rels
          RETURN labels(n)[0] + ' ' + coalesce(n.key, '-') + ' ' + rels + ' '
            + reduce(s = '', k IN [k IN keys(n) WHERE k <> 'embedding'] | s + k + '=' + toString(n[k]) + ';') AS row
          ORDER BY row""", Map.of("org", org.toString())).list(r -> r.get("row").asString());
    }
  }

  static Map<String, Object> shared() {
    try (var s = driver.session()) {
      return s.run("""
          MATCH (n) WHERE n.orgId IS NULL
          WITH count(n) AS nodes
          OPTIONAL MATCH (a)-[r]->(b) WHERE a.orgId IS NULL AND b.orgId IS NULL
          RETURN nodes, count(r) AS edges""").single().asMap();
    }
  }

  static long anyNodeOf(OrgId org) {
    try (var s = driver.session()) {
      return s.run("MATCH (n) WHERE n.orgId = $org OR n.key STARTS WITH $org RETURN count(n) AS c",
          Map.of("org", org.toString())).single().get("c").asLong();
    }
  }

  static Map<String, String> fileHashes(OrgId org) throws Exception {
    Map<String, String> out = new TreeMap<>();
    Path folder = data.resolve(org.toString());
    try (var walk = Files.walk(folder)) {
      for (Path p : walk.filter(Files::isRegularFile).toList()) {
        out.put(folder.relativize(p).toString(),
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));
      }
    }
    return out;
  }

  // ---- the test ------------------------------------------------------------------------------------------------

  @Test
  void deletingOneOrganizationLeavesNothingOfItAndTheOtherExactlyAsItWas() throws Exception {
    Seeded a = seed("Org A to delete", "admin-a@a.example");
    Seeded b = seed("Org B to keep", "admin-b@b.example");

    // Everything is there for A, in every place.
    Map<String, List<String>> aBefore = dbRows(a);
    assertThat(aBefore).allSatisfy((table, list) -> assertThat(list).as("A in " + table).isNotEmpty());
    assertThat(rows("select state from approval_requests where org_id = ?", a.org().value()))
        .contains("OPEN", "EXECUTED");
    assertThat(rows("select status from policy_documents where org_id = ?", a.org().value()))
        .contains("READY", "REMOVED");
    assertThat(rows("select kind from requirement_overrides where org_id = ?", a.org().value()))
        .containsExactlyInAnyOrder("ADD", "TIGHTEN");
    assertThat(rows("select action_type from outbox_messages where org_id = ?", a.org().value()))
        .contains("notice:escalation");
    assertThat(nodes(a.org())).anyMatch(n -> n.startsWith("Packet")).anyMatch(n -> n.startsWith("Document"))
        .anyMatch(n -> n.startsWith("Applicant")).anyMatch(n -> n.contains("orphan"))
        .anyMatch(n -> n.startsWith("PolicyChunk") && !n.contains("orphan"));
    assertThat(fileHashes(a.org())).containsKey("packets/" + a.packets().get(0) + "/.put-123.tmp");

    Map<String, List<String>> bBefore = dbRows(b);
    List<String> bNodes = nodes(b.org());
    Map<String, String> bFiles = fileHashes(b.org());
    Map<String, Object> sharedBefore = shared();
    assertThat(bNodes).isNotEmpty();

    UUID root = bean(UserStore.class).findByEmail("root@example.org").orElseThrow().userId();
    OffboardingJob job = bean(OffboardingService.class).request(a.name(), root);
    var store = bean(OffboardingStore.class);
    eventually("deletion DONE", () -> store.job(job.jobId()).orElseThrow().state() == OffboardingJob.State.DONE);
    OffboardingJob done = store.job(job.jobId()).orElseThrow();

    // Nothing of A remains: no row with its id in any table (the deletion's record aside), no session or sign-in
    // attempt of its people, no node, no file.
    for (String t : baseTables()) {
      if (t.equals("org_offboardings")) {
        continue;
      }
      assertThat(rows("select count(*) from " + t + " x where x::text like ?", "%" + a.org() + "%"))
          .as("rows of A in " + t).containsExactly("0");
    }
    assertThat(dbRows(a)).allSatisfy((table, list) -> assertThat(list).as("A in " + table).isEmpty());
    assertThat(anyNodeOf(a.org())).as("nodes of A").isZero();
    assertThat(data.resolve(a.org().toString())).doesNotExist();
    try (var walk = Files.walk(data)) {
      assertThat(walk.map(Path::toString).filter(p -> p.contains(a.org().toString()))).isEmpty();
    }
    assertThat(login(a.email(), "long-password-123")).isEqualTo(401);
    assertThat(rows("select count(*) from org_offboardings where org_id = ?", a.org().value()))
        .as("only the record keeps A's id").containsExactly("1");

    // The record: counts per place and A's usage; no names, emails or contents.
    assertThat(done.counts()).containsEntry("packets", 2L).containsEntry("organizations", 1L)
        .containsEntry("requirement_overrides", 2L).containsEntry("policy_documents", 2L)
        .containsEntry("spring_session", 1L).containsEntry("sign_in_attempts", 2L).containsKey("graph_nodes")
        .containsKey("files");
    assertThat(done.counts().get("files")).isGreaterThanOrEqualTo(4L);
    assertThat(done.usage()).singleElement().satisfies(u -> assertThat(u.reviews()).isEqualTo(2));
    String record = String.join("|", rows("select x::text from org_offboardings x where org_id = ?", a.org().value()));
    assertThat(record).doesNotContain(a.name(), a.email(), "Riley", a.packets().get(0));

    // B is exactly as it was, and so are the shared regulations.
    assertThat(dbRows(b)).isEqualTo(bBefore);
    assertThat(nodes(b.org())).isEqualTo(bNodes);
    assertThat(fileHashes(b.org())).isEqualTo(bFiles);
    assertThat(shared()).isEqualTo(sharedBefore);
    assertThat(login(b.email(), "long-password-123")).isEqualTo(200);
  }

}
