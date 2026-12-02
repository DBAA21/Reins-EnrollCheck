package org.enrollcheck.core.actors;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.Page;
import org.enrollcheck.core.spi.DocumentTypeDef;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.spi.ExtractedDocument;
import org.enrollcheck.core.spi.Requirement;

/** Domain-free prompts for the Reviewer. All domain content comes from the plugin and the packet. */
final class ReviewerPrompts {

  private ReviewerPrompts() {}

  static final String EXTRACT_SYSTEM = """
      You extract fields from the documents in one submitted packet, as the first step of a document review.
      For each document, call record_document_fields exactly once. Use the document type that fits its content \
      (the declared type is a hint), and list every field defined for that type.
      Use null for a field that is absent, blank or unreadable. For every non-null value, give the page number and a \
      short verbatim quote from that page. For a signature field, the value is the name as written on the signature \
      line, or null if the line is blank. Do not guess or infer values that are not on the page.""";

  static final String PROPOSE_SYSTEM = """
      You review one packet after deterministic checks have already run. Those checks are listed below; do not repeat \
      them. Report only problems they cannot express: information that disagrees across documents in a way that \
      matters for one of the requirements.
      Every finding needs the requirementId it affects, at least one verbatim evidence quote with its page number, and \
      at least one citation chunkId taken from the passages below or from search_regulations.
      When you are done, call submit_findings exactly once. Submit an empty list if you found nothing.""";

  static final String CORRECTION = "Your last output was not valid. Fix the problems listed in the tool results and "
      + "continue. This is the only retry.";

  static String extractUser(EnrollCheckPlugin plugin, Packet packet) {
    StringBuilder sb = new StringBuilder();
    sb.append("Document types and their fields:\n");
    for (DocumentTypeDef t : plugin.requirements().documentTypes()) {
      sb.append("- ").append(t.id()).append(" (").append(t.label()).append("): ")
          .append(String.join(", ", t.fields())).append('\n');
    }
    sb.append('\n');
    appendDocuments(sb, packet);
    return sb.toString();
  }

  static String proposeUser(
      EnrollCheckPlugin plugin, Packet packet, java.util.Set<String> requirementIds,
      Map<String, ExtractedDocument> extracted, List<Finding> ruleFindings, List<ScoredPassage> passages) {
    StringBuilder sb = new StringBuilder();
    sb.append("Requirements that apply to this packet:\n");
    for (Requirement r : plugin.requirements().requirements()) {
      if (!requirementIds.contains(r.id())) {
        continue;
      }
      sb.append("- ").append(r.id()).append(": ").append(r.description())
          .append(" (document type ").append(r.documentType()).append(")\n");
    }
    sb.append("\nFindings from the deterministic checks:\n");
    if (ruleFindings.isEmpty()) {
      sb.append("(none)\n");
    }
    for (Finding f : ruleFindings) {
      sb.append("- ").append(f.findingId()).append(' ').append(f.type()).append(' ').append(f.requirementId())
          .append(": ").append(f.description()).append('\n');
    }
    sb.append("\nRegulation passages:\n");
    for (ScoredPassage sp : passages) {
      sb.append("[").append(sp.passage().chunkId()).append("] ").append(sp.passage().section()).append('\n')
          .append(sp.passage().text()).append("\n\n");
    }
    sb.append("Extracted fields:\n");
    for (ExtractedDocument d : extracted.values()) {
      sb.append("- ").append(d.documentId()).append(" (").append(d.documentType()).append("): ")
          .append(d.fields().entrySet().stream()
              .map(e -> e.getKey() + "=" + e.getValue().value())
              .collect(Collectors.joining(", ")))
          .append('\n');
    }
    sb.append('\n');
    appendDocuments(sb, packet);
    return sb.toString();
  }

  private static void appendDocuments(StringBuilder sb, Packet packet) {
    sb.append("Packet ").append(packet.packetId()).append(", as of ").append(packet.asOfDate()).append(".\n");
    if (!packet.attributes().isEmpty()) {
      sb.append("Applicant attributes: ").append(packet.attributes()).append('\n');
    }
    for (Document d : packet.documents()) {
      sb.append("\n=== Document ").append(d.documentId()).append(" (declared type: ").append(d.declaredType())
          .append(") ===\n");
      for (Page p : d.pages()) {
        sb.append("--- page ").append(p.number()).append(" ---\n").append(p.text()).append('\n');
      }
    }
  }
}
