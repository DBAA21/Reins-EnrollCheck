package org.enrollcheck.testkit;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import com.typesafe.config.ConfigFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.actors.SessionDeps;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.packet.ManifestLoader;
import org.enrollcheck.core.packet.PacketValidationException;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.requirements.RuleEngine;
import org.enrollcheck.core.requirements.RuleResult;

/**
 * What a plugin's tests need from EnrollCheck, without importing the core (PX-01): ServiceLoader
 * discovery, packet folders, the rule engine (standard checks plus the plugin's rules) and one offline
 * review of a packet.
 */
public final class PluginTestKit {

  private PluginTestKit() {}

  /** The ids of every plugin ServiceLoader finds on the classpath. */
  public static Set<String> discoveredIds() {
    return PluginRegistry.fromClasspath().ids();
  }

  /** The plugin with this id, found the way the app finds it (ServiceLoader). */
  public static Optional<EnrollCheckPlugin> discover(String pluginId) {
    return PluginRegistry.fromClasspath().find(pluginId);
  }

  /** Loads a packet folder (manifest.json plus documents) as the app does, with page text extracted. */
  public static Packet loadPacket(Path packetDir) {
    try {
      return new ManifestLoader().load(packetDir);
    } catch (PacketValidationException e) {
      throw new IllegalArgumentException("Not a valid packet: " + packetDir + ": " + e.getMessage(), e);
    }
  }

  /** Runs every applicable requirement's standard checks and the plugin's rules on these facts. */
  public static List<RuleCheck> runRules(EnrollCheckPlugin plugin, PacketFacts facts) {
    return new RuleEngine(plugin).run(facts).stream().map(PluginTestKit::check).toList();
  }

  /** All findings of {@link #runRules}, in rule order. */
  public static List<FoundIssue> ruleFindings(EnrollCheckPlugin plugin, PacketFacts facts) {
    return runRules(plugin, facts).stream().flatMap(r -> r.findings().stream()).toList();
  }

  /**
   * Reviews one packet folder end to end (full configuration: Reviewer, code pre-check, Judge, approval)
   * with the offline LLM: it extracts no field values and proposes no findings, so the findings are the
   * standard checks' and rules' that need no extracted fields (presence, appliesWhen). Every action is
   * rejected; nothing reaches an outbox. Output goes to a fresh temporary folder.
   */
  public static PacketRun reviewOffline(EnrollCheckPlugin plugin, Path packetDir) {
    Packet packet = loadPacket(packetDir);
    Path out;
    try {
      out = Files.createTempDirectory("enrollcheck-testkit-");
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    var config = ConfigFactory.parseMap(Map.of("enrollcheck.output-dir", out.toString()))
        .withFallback(ConfigFactory.load());
    var testKit = ActorTestKit.create("testkit", config);
    try {
      var settings = EnrollCheckSettings.from(config);
      var deps = new SessionDeps(new OfflineLlmClient(), InMemoryKnowledgeStore::new, settings,
          Clock.systemUTC(), Duration.ofMillis(10));
      var supervisor = testKit.spawn(
          ReviewSupervisor.create(new PluginRegistry(List.of(plugin)), deps, new AutoRejectApprover()));
      var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
      supervisor.tell(new ReviewSupervisor.SubmitPacket(packet, ReviewConfig.FULL, probe.getRef()));
      var result = probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, Duration.ofSeconds(30));
      if (result instanceof ReviewSupervisor.ReviewDone done) {
        var report = done.report();
        return new PacketRun(report.status().name(), report.error(),
            report.findings().stream().map(PluginTestKit::issue).toList(), Path.of(report.trajectoryPath()));
      }
      throw new AssertionError("The packet was not reviewed: " + result);
    } finally {
      testKit.shutdownTestKit();
    }
  }

  private static RuleCheck check(RuleResult r) {
    return new RuleCheck(r.ruleId(), r.requirementId(), Outcome.valueOf(r.outcome().name()),
        r.findings().stream().map(PluginTestKit::issue).toList(), r.notes());
  }

  private static FoundIssue issue(Finding f) {
    return new FoundIssue(f.requirementId(), f.ruleId(), f.type(), f.summary(), f.description(), f.evidence(),
        f.citations().stream().map(c -> new CitationRef(c.ruleId(), c.chunkId(), c.section())).toList(),
        f.status().name());
  }
}
