package org.enrollcheck.plugin.tiny;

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

/** A one-requirement plugin for the testkit's own tests (the real plugins depend on the testkit). */
public final class TinyPlugin implements EnrollCheckPlugin {

  private final RequirementSet requirements =
      RequirementSet.fromYaml(open("requirements.yaml"), "tiny/requirements.yaml");

  @Override
  public String id() {
    return "tiny";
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
    return Corpus.fromMarkdown("tiny-policy", read("policy.md"));
  }

  @Override
  public Set<ActionType> actionsRequiringApproval() {
    return Set.of(new ActionType("document_request", "applicant", read("request.txt")));
  }

  private static InputStream open(String name) {
    return TinyPlugin.class.getClassLoader().getResourceAsStream("tiny/" + name);
  }

  private static String read(String name) {
    try (InputStream in = open(name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
