package org.enrollcheck.core.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.requirements.RuleEngine;
import org.enrollcheck.core.requirements.RuleResult;
import org.enrollcheck.core.spi.ActionType;
import org.enrollcheck.core.spi.Corpus;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.spi.ExtractedDocument;
import org.enrollcheck.core.spi.ExtractedField;
import org.enrollcheck.core.spi.PacketFacts;
import org.enrollcheck.core.spi.RequirementSet;
import org.enrollcheck.core.spi.ReviewRule;

/**
 * A neutral domain with one requirement per standard check (test resources fake-checks/), plus
 * helpers to run one check on a packet with extracted fields. Not registered for ServiceLoader.
 */
public final class ChecksPlugin implements EnrollCheckPlugin {

  public static final String ID = "fake-checks";

  private final RequirementSet requirements = RequirementSet.fromYaml(resource("fake-checks/requirements.yaml"),
      "fake-checks/requirements.yaml");
  private final Corpus corpus = Corpus.fromMarkdown("check-rules", text("fake-checks/corpus.md"));

  @Override
  public String id() {
    return ID;
  }

  @Override
  public RequirementSet requirements() {
    return requirements;
  }

  @Override
  public List<ReviewRule> rules() {
    return List.of();
  }

  @Override
  public Corpus corpus() {
    return corpus;
  }

  @Override
  public Set<ActionType> actionsRequiringApproval() {
    return Set.of();
  }

  /** The result of one rule id, e.g. {@code FC-SIG:signature}. */
  public RuleResult run(PacketFacts facts, String ruleId) {
    return new RuleEngine(this).run(facts).stream().filter(r -> r.ruleId().equals(ruleId)).findFirst()
        .orElseThrow(() -> new AssertionError("no result for " + ruleId));
  }

  public static TestPackets packet(String id) {
    return TestPackets.packet(id).plugin(ID).asOf(LocalDate.of(2026, 9, 1));
  }

  /** Extracted fields by document id; build with {@link #doc}. */
  public static PacketFacts facts(Packet packet, ExtractedDocument... docs) {
    Map<String, ExtractedDocument> byId = new LinkedHashMap<>();
    for (ExtractedDocument d : docs) {
      byId.put(d.documentId(), d);
    }
    return new PacketFacts(packet, byId);
  }

  /** {@code doc("d1", "form", "holderName", "Alex", "holderSignature", null)}; page 1, quote = value. */
  public static ExtractedDocument doc(String documentId, String type, String... namesAndValues) {
    Map<String, ExtractedField> fields = new LinkedHashMap<>();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      String v = namesAndValues[i + 1];
      fields.put(namesAndValues[i], v == null ? new ExtractedField(null, null, null) : new ExtractedField(v, 1, v));
    }
    return new ExtractedDocument(documentId, type, fields);
  }

  private static InputStream resource(String name) {
    InputStream in = ChecksPlugin.class.getClassLoader().getResourceAsStream(name);
    if (in == null) {
      throw new IllegalStateException("missing test resource " + name);
    }
    return in;
  }

  private static String text(String name) {
    try (InputStream in = resource(name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
