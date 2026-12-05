package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Arrays;
import java.util.List;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.Requirement;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The citation side panel (DESIGN.md pattern c): one regulation passage of a plugin's corpus, with its source and a
 * plain line on why it applies. {@code chunkId} is the citation's id; its {@code #} is sent encoded ({@code %23}).
 */
@RestController
public class PassageController {

  private final ReviewService reviews;

  public PassageController(ReviewService reviews) {
    this.reviews = reviews;
  }

  /**
   * The shape of the frontend's {@code Passage}. The whole passage is what a citation points at, so there is no
   * single paragraph to {@code highlight}; {@code version} and {@code fullTextUrl} are left out until plugins give them.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record PassageView(String chunkId, String sectionLabel, String source, String version,
      List<String> paragraphs, Integer highlight, String whyApplies, String fullTextUrl) {}

  /** {@code requirementId}, optional: the requirement the finding is about, so the reason names it. */
  @GetMapping("/api/plugins/{pluginId}/passages/{chunkId}")
  public PassageView passage(@PathVariable("pluginId") String pluginId, @PathVariable("chunkId") String chunkId,
      @RequestParam(name = "requirementId", required = false) String requirementId) {
    EnrollCheckPlugin plugin = reviews.registry().find(pluginId)
        .orElseThrow(() -> new NotFoundException("There is no installed checklist " + pluginId + "."));
    Passage p = plugin.corpus().passage(chunkId)
        .orElseThrow(() -> new NotFoundException("This checklist has no rule passage " + chunkId + "."));
    return view(p, plugin, requirementId);
  }

  static PassageView view(Passage p, EnrollCheckPlugin plugin, String requirementId) {
    String source = p.source() != null ? p.source() : p.chunkId().substring(0, Math.max(0, p.chunkId().indexOf('#')));
    List<String> paragraphs = Arrays.stream(p.text().split("\\R\\s*\\R")).map(String::strip)
        .filter(s -> !s.isEmpty()).toList();
    return new PassageView(p.chunkId(), p.section(), source, null, paragraphs, null,
        whyApplies(p, plugin, requirementId), null);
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
