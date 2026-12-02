package org.enrollcheck.core.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.enrollcheck.core.spi.ActionType;
import org.enrollcheck.core.spi.Corpus;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.spi.RequirementSet;
import org.enrollcheck.core.spi.ReviewRule;

/** A neutral "permit" domain for core tests. Registered for ServiceLoader in test resources. */
public class FakePlugin implements EnrollCheckPlugin {

  public static final String ID = "fake-permit";
  public static final ActionType REMINDER =
      new ActionType("reminder_email", "holder", "Packet {{packetId}} needs attention:\n{{findings}}");

  private final RequirementSet requirements;
  private final Corpus corpus;
  private final List<ReviewRule> rules;
  private final Set<ActionType> actions;

  /** Used by ServiceLoader. */
  public FakePlugin() {
    this(List.of(), Set.of(REMINDER));
  }

  public FakePlugin(List<ReviewRule> rules, Set<ActionType> actions) {
    this.requirements = RequirementSet.fromYaml(resource("fake-permit/requirements.yaml"), "requirements.yaml");
    this.corpus = Corpus.fromMarkdown("permit-rules", text("fake-permit/corpus.md"));
    this.rules = List.copyOf(rules);
    this.actions = Set.copyOf(actions);
  }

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
    return rules;
  }

  @Override
  public Corpus corpus() {
    return corpus;
  }

  @Override
  public Set<ActionType> actionsRequiringApproval() {
    return actions;
  }

  private static InputStream resource(String name) {
    InputStream in = FakePlugin.class.getClassLoader().getResourceAsStream(name);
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
