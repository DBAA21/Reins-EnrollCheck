package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Organization;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DR-17, FR-03 (line S): a packet's as-of date is today in its organization's zone when it is submitted or run again,
 * through PacketService, never the server's zone. The zone is read before anything is written: when it can't be read
 * the request fails with 503 and leaves no packet and no file.
 */
class OrgAsOfDateTest {

  @TempDir Path data;

  private static final Map<String, String> APPLICANT =
      Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org");
  private static final Map<String, String> TYPES = Map.of("application_form.md", "application_form");

  private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
  /** A clock the test moves; its own zone is Tokyo on purpose, to prove the as-of date never uses a clock's zone. */
  private final Clock clock = new Clock() {
    @Override
    public ZoneId getZone() {
      return ZoneId.of("Asia/Tokyo");
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now.get();
    }
  };

  private final AtomicBoolean down = new AtomicBoolean();
  private final InMemoryOrganizationStore memory = new InMemoryOrganizationStore(Clock.systemUTC());
  private final OrganizationStore orgs = new FlakySettings(memory, down);
  private InMemoryPacketData packets;
  private PacketRepository store;
  private ReviewService reviews;
  private PacketService service;

  private WebSettings web() {
    return new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
  }

  private void start() {
    packets = new InMemoryPacketData();
    store = TestRepos.repository(web(), packets);
    reviews = new ReviewService(web(), PluginRegistry.fromClasspath(), new OfflineLlmClient(), new AutoRejectApprover(),
        packets);
    service = new PacketService(reviews, store, web(), new PacketProgress(), new WebApprover(), orgs, clock,
        UploadScanner.NONE, new OrgTime(orgs, new TimeSettings("UTC")));
  }

  @AfterEach
  void stop() throws Exception {
    if (service != null) {
      service.destroy();
      reviews.destroy();
    }
  }

  private OrgId org(String name, String zone) {
    OrgId id = memory.create(name, zone).orgId();
    memory.setPluginEnabled(id, "library-card", true);
    return id;
  }

  private static List<PacketService.Upload> form() throws Exception {
    var f = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    return List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(f)));
  }

  private StoredPacket submit(OrgId org, String at) throws Exception {
    now.set(Instant.parse(at));
    return service.create(org, "library-card", APPLICANT, TYPES, form());
  }

  private StoredPacket finished(OrgId org, String id) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    StoredPacket p = store.find(org, id).orElseThrow();
    while ((p.status() == PacketStatus.REVIEWING || p.status() == PacketStatus.NEEDS_APPROVAL
        || p.status() == PacketStatus.UPLOADED) && Instant.now().isBefore(until)) {
      Thread.sleep(50);
      p = store.find(org, id).orElseThrow();
    }
    return p;
  }

  /** 11:30 PM on Mar 7 in New York is already Mar 8 in UTC (and Mar 8 in Tokyo, the clock's own zone). */
  @Test
  void anEveningInNewYorkIsStillThatDayThere() throws Exception {
    start();
    OrgId ny = org("NY", "America/New_York");
    OrgId utc = org("UTC org", "UTC");
    assertThat(submit(ny, "2026-03-08T04:30:00Z").asOfDate()).isEqualTo(LocalDate.of(2026, 3, 7));
    assertThat(submit(utc, "2026-03-08T04:30:00Z").asOfDate()).isEqualTo(LocalDate.of(2026, 3, 8));
    assertThat(store.packets(ny)).singleElement().satisfies(p -> assertThat(p.asOfDate()).isEqualTo("2026-03-07"));
  }

  @Test
  void acrossTheDateLineTheAsOfDateIsEachOrganizationsOwnDay() throws Exception {
    start();
    OrgId kiritimati = org("Kiritimati", "Pacific/Kiritimati");
    OrgId pagoPago = org("Pago Pago", "Pacific/Pago_Pago");
    assertThat(submit(kiritimati, "2026-06-30T10:30:00Z").asOfDate()).isEqualTo(LocalDate.of(2026, 7, 1));
    assertThat(submit(pagoPago, "2026-06-30T10:30:00Z").asOfDate()).isEqualTo(LocalDate.of(2026, 6, 29));
  }

  /** An organization without a stored zone (created before V10) follows the platform default. */
  @Test
  void withoutAStoredZoneThePlatformDefaultApplies() throws Exception {
    start();
    OrgId old = org("Before V10", null);
    assertThat(submit(old, "2026-03-08T04:30:00Z").asOfDate()).isEqualTo(LocalDate.of(2026, 3, 8));
  }

  /** FR-26: a re-run is reviewed as of today in the organization's zone as it is now, not the first run's date. */
  @Test
  void aRerunTakesTodayInTheCurrentZone() throws Exception {
    start();
    OrgId org = org("Moving org", "America/New_York");
    var first = submit(org, "2026-03-08T04:30:00Z");
    assertThat(first.asOfDate()).isEqualTo(LocalDate.of(2026, 3, 7));
    assertThat(finished(org, first.packetId()).status()).isEqualTo(PacketStatus.DONE);
    memory.saveSettings(org, "Moving org",
        new OrganizationSettings(null, null, null, "Pacific/Kiritimati", Instant.now(), null));

    now.set(Instant.parse("2026-03-08T11:00:00Z"));
    var again = service.rerun(org, first.packetId());

    assertThat(again.rerunOf()).isEqualTo(first.packetId());
    assertThat(again.asOfDate()).as("Mar 9, 1 AM in Kiritimati").isEqualTo(LocalDate.of(2026, 3, 9));
    assertThat(store.find(org, first.packetId()).orElseThrow().asOfDate()).as("the first run keeps its date")
        .isEqualTo(LocalDate.of(2026, 3, 7));
  }

  /** The owners' pre-write read: a zone that can't be read fails the request with 503 and writes nothing. */
  @Test
  void anUnreadableZoneFailsWith503AndLeavesNothingBehind() throws Exception {
    start();
    OrgId org = org("Down org", "America/New_York");
    down.set(true);

    assertThatThrownBy(() -> submit(org, "2026-03-08T04:30:00Z")).isInstanceOf(StoreUnavailableException.class)
        .satisfies(e -> assertThat(new ApiErrors().storeDown((StoreUnavailableException) e).getStatusCode().value())
            .isEqualTo(503));

    assertThat(store.packets(org)).isEmpty();
    Path orgFiles = data.resolve(org.toString());
    if (Files.exists(orgFiles)) {
      try (var files = Files.walk(orgFiles)) {
        assertThat(files.filter(Files::isRegularFile)).as("no file written").isEmpty();
      }
    }
  }

  /** The organization store, with settings that fail to read while {@code down} is set. */
  private static final class FlakySettings implements OrganizationStore {
    private final InMemoryOrganizationStore inner;
    private final AtomicBoolean down;

    FlakySettings(InMemoryOrganizationStore inner, AtomicBoolean down) {
      this.inner = inner;
      this.down = down;
    }

    @Override
    public java.util.Optional<OrganizationSettings> settings(OrgId orgId) {
      if (down.get()) {
        throw new StoreUnavailableException("Database error (SQL state 08006)", null);
      }
      return inner.settings(orgId);
    }

    @Override
    public Organization create(String name, String timeZone) {
      return inner.create(name, timeZone);
    }

    @Override
    public Organization createWithFirstAdmin(String name, java.util.Set<String> plugins, String timeZone,
        java.util.function.Function<OrgId, UserAccount> firstAdmin) {
      return inner.createWithFirstAdmin(name, plugins, timeZone, firstAdmin);
    }

    @Override
    public java.util.Optional<Organization> find(OrgId orgId) {
      return inner.find(orgId);
    }

    @Override
    public List<Organization> all() {
      return inner.all();
    }

    @Override
    public java.util.Set<String> enabledPlugins(OrgId orgId) {
      return inner.enabledPlugins(orgId);
    }

    @Override
    public void setPluginEnabled(OrgId orgId, String pluginId, boolean enabled) {
      inner.setPluginEnabled(orgId, pluginId, enabled);
    }

    @Override
    public boolean saveSettings(OrgId orgId, String name, OrganizationSettings settings) {
      return inner.saveSettings(orgId, name, settings);
    }
  }
}
