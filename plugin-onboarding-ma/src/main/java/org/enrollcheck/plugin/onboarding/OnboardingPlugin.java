package org.enrollcheck.plugin.onboarding;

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
 * onboarding-ma: Massachusetts employee onboarding paperwork (SPEC section 6): Form I-9 Sections 1 and 2, Form
 * W-4, Form M-4, the PFML notice and the DOR new-hire report. The corpus holds verbatim excerpts of the USCIS, IRS,
 * DOR and DFML documents in sources/onboarding-ma. Business days are Monday to Friday (the core's default
 * calendar); the sources give no holiday list (DECISIONS).
 */
public final class OnboardingPlugin implements EnrollCheckPlugin {

  public static final String ID = "onboarding-ma";
  private static final String BASE = "onboarding-ma/";

  /** One Markdown file per source document, under onboarding-ma/corpus/. The file stem is the chunkId prefix. */
  static final List<String> CORPUS_FILES = List.of("uscis-i9-instructions", "irs-form-w4", "dor-form-m4",
      "dor-withholding-tax-guide", "dor-new-hire-reporting", "dfml-pfml-notice");

  private final RequirementSet requirements =
      RequirementSet.fromYaml(open("requirements.yaml"), BASE + "requirements.yaml");
  private final Corpus corpus = loadCorpus();
  private final List<ReviewRule> rules = List.of(new PfmlAcknowledgmentRule());
  private final Set<ActionType> actions =
      Set.of(new ActionType("document_request", "employee", read("document-request.txt"),
          "Your onboarding paperwork: items still needed", "employeeName"));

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
    InputStream in = OnboardingPlugin.class.getClassLoader().getResourceAsStream(BASE + name);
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
