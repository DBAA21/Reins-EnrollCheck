package org.enrollcheck.plugin.daycare;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.Page;
import org.enrollcheck.core.spi.ExtractedDocument;
import org.enrollcheck.core.spi.ExtractedField;
import org.enrollcheck.core.spi.PacketFacts;

/** Builds daycare packets with extracted fields for rule tests (as the Reviewer would record them). */
final class Facts {

  private final List<Document> docs = new ArrayList<>();
  private final Map<String, ExtractedDocument> extracted = new LinkedHashMap<>();

  static Facts packet() {
    return new Facts();
  }

  /** {@code doc("d1", "physical-exam", "examDate", "2026-06-10", "practitionerSignature", null)}. */
  Facts doc(String id, String type, String... namesAndValues) {
    docs.add(new Document(id, type, id + ".md", List.of(new Page(1, "synthetic"))));
    Map<String, ExtractedField> fields = new LinkedHashMap<>();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      String v = namesAndValues[i + 1];
      fields.put(namesAndValues[i], v == null ? new ExtractedField(null, null, null) : new ExtractedField(v, 1, v));
    }
    extracted.put(id, new ExtractedDocument(id, type, fields));
    return this;
  }

  /** A document in the packet whose fields were not extracted. */
  Facts unextracted(String id, String type) {
    docs.add(new Document(id, type, id + ".md", List.of(new Page(1, "synthetic"))));
    return this;
  }

  PacketFacts build() {
    return new PacketFacts(new Packet("dc-test", DaycarePlugin.ID, LocalDate.of(2026, 9, 1), Map.of(), docs), extracted);
  }

  /** Fields of the samples/daycare/complete documents, by document id. */
  static Map<String, ExtractedDocument> completeSample() {
    return packet()
        .doc("d1", "emergency-contacts", "childName", "Jordan Avery Sample", "childDateOfBirth", "2023-05-17",
            "contact1Name", "Morgan Lee", "contact1Phone", "(555) 010-0177", "contact1Address", "48 Sample Road",
            "contact2Name", "Taylor Brooks", "contact2Phone", "(555) 010-0190", "contact2Address", "9 Demo Avenue")
        .doc("d2", "immunization-record", "childName", "Jordan Avery Sample", "childDateOfBirth", "2023-05-17",
            "providerName", "Dr. Pat Example, MD", "providerSignature", "Pat Example", "certificationDate", "2026-06-10",
            "doseDates", "DTaP 2023-07-20, 2023-09-21, 2023-11-22, 2024-08-19; IPV 2023-07-20, 2023-09-21, 2024-05-17")
        .doc("d3", "physical-exam", "childName", "Jordan Avery Sample", "childDateOfBirth", "2023-05-17",
            "examDate", "2026-06-10", "practitionerName", "Pat Example, MD", "practitionerSignature", "Pat Example",
            "statementDate", "2026-06-10")
        .doc("d4", "enrollment-agreement", "childName", "Jordan Avery Sample", "childDateOfBirth", "2023-05-17",
            "parentName", "Casey Sample", "parentSignature", "Casey Sample", "signatureDate", "2026-08-20")
        .extracted;
  }
}
