package org.enrollcheck.plugin.daycare;

import java.util.Optional;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.spi.ExtractedField;
import org.enrollcheck.core.spi.PacketFacts;

/** Small helpers for reading extracted fields in this plugin's rules. */
final class Fields {

  private Fields() {}

  /** The field as extracted, or empty if the document or field was not extracted. */
  static Optional<ExtractedField> get(PacketFacts facts, String documentId, String field) {
    return facts.fields(documentId).map(d -> d.fields().get(field));
  }

  /** The trimmed value, or empty when not extracted or blank. */
  static Optional<String> value(PacketFacts facts, String documentId, String field) {
    return get(facts, documentId, field).map(ExtractedField::value).map(String::strip).filter(v -> !v.isEmpty());
  }

  static boolean extracted(PacketFacts facts, String documentId, String field) {
    return get(facts, documentId, field).isPresent();
  }

  /** Evidence pointing at a field: its quote when there is one, otherwise the blank field. */
  static Evidence evidence(PacketFacts facts, String documentId, String field) {
    var f = get(facts, documentId, field);
    if (f.isPresent() && f.get().page() != null && f.get().quote() != null && !f.get().quote().isBlank()) {
      return Evidence.quote(documentId, f.get().page(), f.get().quote());
    }
    return Evidence.field(documentId, field, f.map(ExtractedField::page).orElse(null));
  }
}
