package org.enrollcheck.plugin.daycare;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.api.ReviewRule;

/**
 * daycare-ma: Massachusetts EEC childcare enrollment records (SPEC section 5). Requirements DC-01..05
 * rest on 606 CMR 7.00; the corpus also holds six other EEC regulations as retrieval neighbors.
 */
public final class DaycarePlugin implements EnrollCheckPlugin {

  public static final String ID = "daycare-ma";
  private static final String BASE = "daycare-ma/";

  /** One Markdown file per regulation, under daycare-ma/corpus/. The file stem is the chunkId prefix. */
  static final List<String> CORPUS_FILES = List.of(
      "eec-606-cmr-7", "eec-606-cmr-3", "eec-606-cmr-5", "eec-606-cmr-10", "eec-606-cmr-14", "eec-606-cmr-15",
      "occs-102-cmr-1");

  private final RequirementSet requirements =
      RequirementSet.fromYaml(open("requirements.yaml"), BASE + "requirements.yaml");
  private final Corpus corpus = loadCorpus();
  private final List<ReviewRule> rules = List.of(new ImmunizationRecordRule(), new EmergencyContactsRule());
  private final Set<ActionType> actions = Set.of(new ActionType("reminder_email", "parent", read("reminder.txt"),
      "Enrollment records for {{childName}}: items still needed", "parentName"));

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

  private static Corpus loadCorpus() {
    List<Corpus> parts = new ArrayList<>();
    for (String stem : CORPUS_FILES) {
      parts.add(Corpus.fromMarkdown(stem, read("corpus/" + stem + ".md")));
    }
    return Corpus.merge(parts);
  }

  private static InputStream open(String name) {
    InputStream in = DaycarePlugin.class.getClassLoader().getResourceAsStream(BASE + name);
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
