package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Arrays;
import java.util.List;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.core.knowledge.PassageScope;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyPassage;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The citation side panel (DESIGN.md pattern c): one regulation passage of a plugin's corpus, or one of the signed-in
 * organization's own policy passages (KL-03, scope ORG), with its source and a plain line on why it applies. {@code chunkId} is the citation's id; its {@code #} is sent encoded ({@code %23}).
 */
@RestController
public class PassageController {

  /** KL-02, owner decision: a citation of the organization's own removed policy document. */
  static final String REMOVED = "This policy document was removed.";

  private final ReviewService reviews;
  private final KnowledgeRepository knowledge;

  public PassageController(ReviewService reviews, KnowledgeRepository knowledge) {
    this.reviews = reviews;
    this.knowledge = knowledge;
  }

  /**
   * The shape of the frontend's {@code Passage}. The whole passage is what a citation points at, so there is no
   * single paragraph to {@code highlight}; {@code version} and {@code fullTextUrl} are left out until plugins give them.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record PassageView(String chunkId, String sectionLabel, String source, String version,
      List<String> paragraphs, Integer highlight, String whyApplies, String fullTextUrl, String scope) {}

  /** {@code requirementId}, optional: the requirement the finding is about, so the reason names it. */
  @GetMapping("/api/plugins/{pluginId}/passages/{chunkId}")
  public PassageView passage(@PathVariable("pluginId") String pluginId, @PathVariable("chunkId") String chunkId,
      @RequestParam(name = "requirementId", required = false) String requirementId, Principal principal) {
    EnrollCheckPlugin plugin = reviews.registry().find(pluginId)
        .orElseThrow(() -> new NotFoundException("There is no installed checklist " + pluginId + "."));
    NotFoundException none = new NotFoundException("This checklist has no rule passage " + chunkId + ".");
    if (PassageScope.isPolicy(chunkId)) {
      return policy(CurrentOrg.of(principal), plugin, chunkId, none);
    }
    Passage p = plugin.corpus().passage(chunkId).orElseThrow(() -> none);
    return view(p, plugin, requirementId);
  }

  /**
   * KL-03, review finding 4: an organization policy passage resolves only in its own organization. Another
   * organization's id, or one that doesn't exist, gets the same answer as an unknown passage (no existence oracle);
   * the organization's own removed document says it was removed.
   */
  private PassageView policy(OrgId orgId, EnrollCheckPlugin plugin, String chunkId, NotFoundException none) {
    var doc = knowledge.find(orgId, PassageScope.documentIdOf(chunkId))
        .filter(d -> d.pluginId().equals(plugin.id())).orElseThrow(() -> none);
    if (doc.status() == PolicyDocument.Status.REMOVED || doc.status() == PolicyDocument.Status.REMOVING) {
      throw new NotFoundException(REMOVED);
    }
    Passage p = knowledge.readyPassages(orgId, plugin.id()).stream()
        .filter(x -> x.documentId().equals(doc.id()) && x.passage().chunkId().equals(chunkId))
        .map(PolicyPassage::passage).findFirst().orElseThrow(() -> none);
    return new PassageView(p.chunkId(), p.section(), doc.fileName(), null, paragraphs(p), null,
        "This is your organization's own policy.", null, PassageScope.ORG.name());
  }

  static PassageView view(Passage p, EnrollCheckPlugin plugin, String requirementId) {
    String source = p.source() != null ? p.source() : p.chunkId().substring(0, Math.max(0, p.chunkId().indexOf('#')));
    return new PassageView(p.chunkId(), p.section(), source, null, paragraphs(p), null,
        whyApplies(p, plugin, requirementId), null, PassageScope.SHARED.name());
  }

  private static List<String> paragraphs(Passage p) {
    return Arrays.stream(p.text().split("\\R\\s*\\R")).map(String::strip).filter(s -> !s.isEmpty()).toList();
  }

  /** One plain sentence, from the requirements that cite the passage (requirements.yaml). */
  static String whyApplies(Passage p, EnrollCheckPlugin plugin, String requirementId) {
    var set = plugin.requirements();
    if (requirementId != null) {
      var r = set.requirement(requirementId);
      if (r.isPresent() && r.get().citations().contains(p.chunkId())) {
        return "This is the rule behind the requirement: " + sentence(r.get().description());
      }
    }
    List<String> citing = set.requirements().stream().filter(r -> r.citations().contains(p.chunkId()))
        .map(Requirement::description).toList();
    if (citing.size() == 1) {
      return "This is the rule behind the requirement: " + sentence(citing.get(0));
    }
    if (!citing.isEmpty()) {
      return "This rule is behind " + citing.size() + " requirements, including: " + sentence(citing.get(0));
    }
    return "The review found this passage when it looked up the rule for this issue.";
  }

  private static String sentence(String s) {
    String t = s.strip();
    return t.endsWith(".") ? t : t + ".";
  }
}
