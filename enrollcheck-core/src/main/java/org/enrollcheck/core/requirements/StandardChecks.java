package org.enrollcheck.core.requirements;

import org.enrollcheck.api.internal.RequirementsLoader;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.api.BusinessCalendar;
import org.enrollcheck.api.CandidateFinding;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.DateValues;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.ExtractedDocument;
import org.enrollcheck.api.ExtractedField;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;

/**
 * The standard, domain-free checks declared in requirements.yaml (FR-11). Parameters are validated
 * by {@link RequirementsLoader}. All dates are compared with the packet's asOfDate (FR-03).
 *
 * <p>A check that needs a field which was not extracted, or a date it cannot read, produces no
 * finding and a note instead; the engine then reports INDETERMINATE.
 */
final class StandardChecks {

  private StandardChecks() {}

  /** Findings (empty = pass) plus notes on what could not be checked. */
  record Outcome(List<CandidateFinding> findings, List<String> notes) {
    Outcome {
      findings = List.copyOf(findings);
      notes = List.copyOf(notes);
    }
  }

  static Optional<Outcome> run(
      CheckSpec check, Requirement requirement, RequirementSet set, PacketFacts facts, BusinessCalendar calendar) {
    return switch (check.kind()) {
      case "presence" -> Optional.of(presence(check, requirement, set, facts));
      case "signature" -> Optional.of(signature(check, requirement, facts));
      case "expiry" -> Optional.of(expiry(check, requirement, facts));
      case "deadline" -> Optional.of(deadline(check, requirement, facts, calendar));
      case "consistency" -> Optional.of(consistency(check, facts));
      default -> Optional.empty();
    };
  }

  /**
   * MISSING when the packet has no document of the requirement's type, or, with {@code anyOf}, of
   * any of the listed types.
   */
  static Outcome presence(CheckSpec check, Requirement requirement, RequirementSet set, PacketFacts facts) {
    List<String> types = check.params().containsKey("anyOf")
        ? strings(check.params().get("anyOf")) : List.of(requirement.documentType());
    if (types.stream().anyMatch(t -> !facts.documentsOfType(t).isEmpty())) {
      return new Outcome(List.of(), List.of());
    }
    String labels = types.stream()
        .map(t -> set.documentType(t).map(DocumentTypeDef::label).orElse(t))
        .collect(Collectors.joining(" or "));
    return new Outcome(List.of(new CandidateFinding(
        FindingType.MISSING, labels + " is missing from the packet",
        List.of(Evidence.absence(facts.packet().documentIds())))), List.of());
  }

  /** UNSIGNED when the signature field of a document of the requirement's type is blank. */
  static Outcome signature(CheckSpec check, Requirement requirement, PacketFacts facts) {
    String field = (String) check.params().get("field");
    List<CandidateFinding> findings = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    for (Document d : facts.documentsOfType(requirement.documentType())) {
      Optional<ExtractedField> f = extracted(facts, d, field);
      if (f.isEmpty()) {
        notes.add(d.documentId() + ": field " + field + " was not extracted");
      } else if (isBlank(f.get().value())) {
        findings.add(new CandidateFinding(FindingType.UNSIGNED,
            "Document " + d.documentId() + " is not signed (" + field + " is blank)",
            List.of(Evidence.field(d.documentId(), field, f.get().page()))));
      }
    }
    return new Outcome(findings, notes);
  }

  /** EXPIRED when the date field plus the validity period falls before the asOfDate. */
  static Outcome expiry(CheckSpec check, Requirement requirement, PacketFacts facts) {
    String field = (String) check.params().get("field");
    long validFor = ((Number) check.params().get("validFor")).longValue();
    String unit = (String) check.params().get("unit");
    List<CandidateFinding> findings = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    for (Document d : facts.documentsOfType(requirement.documentType())) {
      Optional<LocalDate> date = date(facts, d, field, notes);
      if (date.isEmpty()) {
        continue;
      }
      LocalDate validUntil = switch (unit) {
        case "days" -> date.get().plusDays(validFor);
        case "months" -> date.get().plusMonths(validFor);
        case "years" -> date.get().plusYears(validFor);
        default -> throw new IllegalStateException("unit " + unit + " should have been rejected by the loader");
      };
      if (validUntil.isBefore(facts.asOfDate())) {
        findings.add(new CandidateFinding(FindingType.EXPIRED,
            "Document " + d.documentId() + " " + field + " " + date.get() + " is past its validity of " + validFor
                + " " + unit + " (valid until " + validUntil + ", as of " + facts.asOfDate() + ")",
            List.of(evidence(d, field, extracted(facts, d, field).orElseThrow()))));
      }
    }
    return new Outcome(findings, notes);
  }

  /**
   * LATE when the date field is after the deadline: {@code within} days (or business days, by the
   * plugin's calendar) after the {@code after} date. {@code after} names an applicant attribute or,
   * failing that, a field of the same document.
   */
  static Outcome deadline(CheckSpec check, Requirement requirement, PacketFacts facts, BusinessCalendar calendar) {
    String field = (String) check.params().get("field");
    long within = ((Number) check.params().get("within")).longValue();
    String unit = (String) check.params().get("unit");
    String after = (String) check.params().get("after");
    List<CandidateFinding> findings = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    for (Document d : facts.documentsOfType(requirement.documentType())) {
      Optional<LocalDate> base;
      Optional<String> attribute = facts.attribute(after);
      if (attribute.isPresent()) {
        base = DateValues.parse(attribute.get());
        if (base.isEmpty()) {
          notes.add("applicant attribute " + after + " is not a date: " + attribute.get());
        }
      } else {
        base = date(facts, d, after, notes);
      }
      Optional<LocalDate> date = date(facts, d, field, notes);
      if (base.isEmpty() || date.isEmpty()) {
        continue;
      }
      LocalDate due = unit.equals("businessDays") ? plusBusinessDays(base.get(), within, calendar)
          : base.get().plusDays(within);
      if (date.get().isAfter(due)) {
        findings.add(new CandidateFinding(FindingType.LATE,
            "Document " + d.documentId() + " " + field + " " + date.get() + " is after the deadline " + due
                + " (" + within + " " + unit + " after " + after + " " + base.get() + ")",
            List.of(evidence(d, field, extracted(facts, d, field).orElseThrow()))));
      }
    }
    return new Outcome(findings, notes);
  }

  /**
   * INCONSISTENT when a field has different values across the documents that carry it. Dates are
   * compared as dates; other values ignoring case, accents, punctuation and extra spaces. One
   * finding per field, with evidence from one document per distinct value.
   */
  static Outcome consistency(CheckSpec check, PacketFacts facts) {
    List<CandidateFinding> findings = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    for (String field : strings(check.params().get("fields"))) {
      List<Map.Entry<Document, ExtractedField>> present = new ArrayList<>();
      for (Document d : facts.packet().documents()) {
        Optional<ExtractedField> f = extracted(facts, d, field);
        if (f.isPresent() && !isBlank(f.get().value())) {
          present.add(Map.entry(d, f.get()));
        }
      }
      // A date field: values that are not readable dates are left out with a note, never a mismatch.
      boolean dateField = present.stream().anyMatch(e -> DateValues.parse(e.getValue().value()).isPresent());
      Map<String, List<Map.Entry<Document, ExtractedField>>> byValue = new LinkedHashMap<>();
      for (var e : present) {
        if (dateField && DateValues.parse(e.getValue().value()).isEmpty()) {
          notes.add(e.getKey().documentId() + ": field " + field + " is not a readable date: " + e.getValue().value());
          continue;
        }
        byValue.computeIfAbsent(comparable(e.getValue().value()), k -> new ArrayList<>()).add(e);
      }
      if (byValue.size() < 2) {
        continue;
      }
      List<Evidence> evidence = new ArrayList<>();
      List<String> shown = new ArrayList<>();
      for (var group : byValue.values()) {
        var first = group.get(0);
        evidence.add(evidence(first.getKey(), field, first.getValue()));
        shown.add("\"" + first.getValue().value() + "\" in "
            + group.stream().map(e -> e.getKey().documentId()).collect(Collectors.joining(", ")));
      }
      findings.add(new CandidateFinding(FindingType.INCONSISTENT,
          field + " differs across documents: " + String.join("; ", shown), evidence));
    }
    return new Outcome(findings, notes);
  }

  // ---- helpers -------------------------------------------------------------------------------

  private static Optional<ExtractedField> extracted(PacketFacts facts, Document d, String field) {
    return facts.fields(d.documentId()).map(ExtractedDocument::fields).map(m -> m.get(field));
  }

  /** The field's date, or empty with a note when it was not extracted, is blank or unreadable. */
  private static Optional<LocalDate> date(PacketFacts facts, Document d, String field, List<String> notes) {
    Optional<ExtractedField> f = extracted(facts, d, field);
    if (f.isEmpty()) {
      notes.add(d.documentId() + ": field " + field + " was not extracted");
      return Optional.empty();
    }
    if (isBlank(f.get().value())) {
      notes.add(d.documentId() + ": field " + field + " is blank");
      return Optional.empty();
    }
    Optional<LocalDate> date = DateValues.parse(f.get().value());
    if (date.isEmpty()) {
      notes.add(d.documentId() + ": field " + field + " is not a readable date: " + f.get().value());
    }
    return date;
  }

  /** A quote when the extraction gave one, otherwise a pointer to the field. */
  private static Evidence evidence(Document d, String field, ExtractedField f) {
    if (f.page() != null && f.quote() != null && !f.quote().isBlank()) {
      return Evidence.quote(d.documentId(), f.page(), f.quote());
    }
    return Evidence.field(d.documentId(), field, f.page());
  }

  static LocalDate plusBusinessDays(LocalDate start, long days, BusinessCalendar calendar) {
    LocalDate d = start;
    long left = days;
    while (left > 0) {
      d = d.plusDays(1);
      if (calendar.isBusinessDay(d)) {
        left--;
      }
    }
    return d;
  }

  static String comparable(String value) {
    Optional<LocalDate> date = DateValues.parse(value);
    if (date.isPresent()) {
      return "date:" + date.get();
    }
    String plain = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return "text:" + plain.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
  }

  private static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  @SuppressWarnings("unchecked")
  private static List<String> strings(Object value) {
    return (List<String>) value;
  }
}
