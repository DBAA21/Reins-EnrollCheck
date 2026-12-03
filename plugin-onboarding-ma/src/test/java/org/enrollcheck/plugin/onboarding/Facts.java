package org.enrollcheck.plugin.onboarding;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.api.ExtractedDocument;
import org.enrollcheck.api.ExtractedField;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.api.model.Page;

/** Builds onboarding packets with extracted fields for rule tests (as the Reviewer would record them). */
final class Facts {

  /** A Monday: Section 2's third business day after it is Thursday 2026-09-17. */
  static final String START = "2026-09-14";

  private final List<Document> docs = new ArrayList<>();
  private final Map<String, ExtractedDocument> extracted = new LinkedHashMap<>();
  private final Map<String, String> applicant = new LinkedHashMap<>(Map.of("startDate", START));

  static Facts packet() {
    return new Facts();
  }

  Facts startDate(String date) {
    applicant.put("startDate", date);
    return this;
  }

  /** {@code doc("d1", "form-i9", "section1Date", "2026-09-14", "employeeSignature", null)}. */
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

  Facts unextracted(String id, String type) {
    docs.add(new Document(id, type, id + ".md", List.of(new Page(1, "synthetic"))));
    return this;
  }

  PacketFacts build() {
    return new PacketFacts(new Packet("ob-test", OnboardingPlugin.ID, LocalDate.of(2026, 10, 30), applicant, docs),
        extracted);
  }
}
