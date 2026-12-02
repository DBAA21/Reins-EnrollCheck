package org.enrollcheck.core.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.enrollcheck.core.knowledge.PluginGraph;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.Page;
import org.enrollcheck.core.spi.EnrollCheckPlugin;

/**
 * The code pre-check that runs before the Judge's Claude call (FR-12, NFR-02), and the structural
 * "supported" test of the evaluation (SPEC section 9). A finding passes when:
 *
 * <ul>
 *   <li>it has at least one citation and one piece of evidence;
 *   <li>every citation resolves: its ruleId is {@code llm:<requirementId>} or a rule that checks the
 *       requirement, and its chunkId is in the plugin's corpus;
 *   <li>unless it is MISSING, every quote is on its cited page of a packet document (ignoring case and
 *       runs of whitespace); a blank-field pointer (no quote) supports only UNSIGNED, and must name a
 *       document of the packet.
 * </ul>
 *
 * Whether the passage really backs the finding is the Judge's question, not this check's.
 */
public final class CitationCheck {

  private CitationCheck() {}

  /** What is wrong with the finding; empty when it passes. */
  public static List<String> problems(Finding f, Packet packet, EnrollCheckPlugin plugin) {
    List<String> out = new ArrayList<>();
    if (f.citations().isEmpty()) {
      out.add("no citation");
    }
    if (f.evidence().isEmpty()) {
      out.add("no evidence");
    }
    var requirement = plugin.requirements().requirement(f.requirementId());
    if (requirement.isEmpty()) {
      out.add("requirement " + f.requirementId() + " is not defined by plugin " + plugin.id());
      return out;
    }
    List<String> rules = PluginGraph.ruleIds(plugin, requirement.get());
    for (Citation c : f.citations()) {
      if (!c.ruleId().equals("llm:" + f.requirementId()) && !rules.contains(c.ruleId())) {
        out.add("citation rule " + c.ruleId() + " does not check " + f.requirementId());
      }
      if (plugin.corpus().passage(c.chunkId()).isEmpty()) {
        out.add("citation " + c.chunkId() + " is not in the corpus");
      }
    }
    if (f.type() == FindingType.MISSING) {
      return out;
    }
    for (Evidence e : f.evidence()) {
      if (e.isAbsence()) {
        out.add("a " + f.type() + " finding cannot rest on the packet's document list");
        continue;
      }
      Document d = packet.document(e.documentId()).orElse(null);
      if (d == null) {
        out.add("document " + e.documentId() + " is not in the packet");
        continue;
      }
      if (e.isBlankField()) {
        if (f.type() != FindingType.UNSIGNED) {
          out.add("a " + f.type() + " finding needs a quote, not only the field " + e.field());
        }
        continue;
      }
      Page page = e.page() == null ? null : d.page(e.page());
      if (e.quote().isBlank()) {
        out.add("an empty quote supports nothing (" + e.documentId() + ")");
      } else if (page == null) {
        out.add("document " + e.documentId() + " has no page " + e.page());
      } else if (!normalize(page.text()).contains(normalize(e.quote()))) {
        out.add("quote \"" + e.quote() + "\" is not on page " + e.page() + " of " + e.documentId());
      }
    }
    return out;
  }

  public static String normalize(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
  }
}
