package org.enrollcheck.plugin.stub;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.api.ReviewRule;

/**
 * M1's stub plugin: a neutral, synthetic domain with one requirement checked by the standard
 * presence rule. It exists to run the core end to end through the real plugin path (ServiceLoader,
 * runtime-only dependency) before the real plugins arrive.
 */
public final class LibraryCardPlugin implements EnrollCheckPlugin {

  public static final String ID = "library-card";
  private static final String BASE = "library-card/";

  private final RequirementSet requirements =
      RequirementSet.fromYaml(open("requirements.yaml"), BASE + "requirements.yaml");
  private final Corpus corpus = Corpus.fromMarkdown("library-card-policy", read("policy.md"));
  private final Set<ActionType> actions = Set.of(new ActionType("reminder_email", "applicant", read("reminder.txt"),
      "Your library card application: items still needed", "applicantName"));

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
    return actions;
  }

  private static InputStream open(String name) {
    InputStream in = LibraryCardPlugin.class.getClassLoader().getResourceAsStream(BASE + name);
    if (in == null) {
      throw new IllegalStateException("missing plugin resource " + BASE + name);
    }
    return in;
  }

  private static String read(String name) {
    try (InputStream in = open(name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
