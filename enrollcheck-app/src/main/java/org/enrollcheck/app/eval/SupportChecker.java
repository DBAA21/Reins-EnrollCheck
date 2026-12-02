package org.enrollcheck.app.eval;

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
 * SPEC section 9: a claim is supported when every citation resolves (its rule belongs to the plugin,
 * its chunk to the corpus) and, unless it is MISSING, its evidence is in the packet: each quote is on
 * its cited page (ignoring case and runs of whitespace). A blank-field pointer (no quote) supports
 * only an UNSIGNED finding, whose evidence is a blank signature line, and must name a document of the
 * packet; for any other type a missing quote means the claim is unsupported. This is the structural check; whether the passage really backs the finding is the
 * separate hand-check of 30 findings per configuration.
 */
public final class SupportChecker {

  private final EnrollCheckPlugin plugin;

  public SupportChecker(EnrollCheckPlugin plugin) {
    this.plugin = plugin;
  }

  public boolean supported(Finding f, Packet packet) {
    if (f.citations().isEmpty() || f.evidence().isEmpty()) {
      return false;
    }
    var requirement = plugin.requirements().requirement(f.requirementId());
    if (requirement.isEmpty()) {
      return false;
    }
    for (Citation c : f.citations()) {
      boolean ruleOk = c.ruleId().equals("llm:" + f.requirementId())
          || PluginGraph.ruleIds(plugin, requirement.get()).contains(c.ruleId());
      if (!ruleOk || plugin.corpus().passage(c.chunkId()).isEmpty()) {
        return false;
      }
    }
    if (f.type() == FindingType.MISSING) {
      return true;
    }
    for (Evidence e : f.evidence()) {
      if (e.isAbsence()) {
        return false;
      }
      Document d = packet.document(e.documentId()).orElse(null);
      if (d == null) {
        return false;
      }
      if (e.isBlankField()) {
        if (f.type() != FindingType.UNSIGNED) {
          return false;
        }
        continue;
      }
      Page page = e.page() == null ? null : d.page(e.page());
      if (page == null || !normalize(page.text()).contains(normalize(e.quote()))) {
        return false;
      }
    }
    return true;
  }

  static String normalize(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
  }
}
