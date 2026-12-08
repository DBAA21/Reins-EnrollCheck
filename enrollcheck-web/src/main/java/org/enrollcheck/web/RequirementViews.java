package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.requirements.Tightening;
import org.enrollcheck.core.store.RequirementOverride;

/**
 * The Requirements screen's shapes (frontend {@code RequirementGroup}, KL-04, KL-05, review M3). Check summaries are
 * plain sentences written here from the checks' parameters and the plugin's labels, with no domain words of their own
 * (UI-11). A plugin requirement keeps the plugin's description; its checks come in plugin order (a check's index is
 * its position); a limit shows the value in force, and names the change behind it only while that change applies.
 */
public final class RequirementViews {

  private RequirementViews() {}

  public record RequirementGroup(String pluginId, List<RequirementView> requirements) {}

  public record DocumentTypeRef(String id, String label) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record RequirementView(String requirementId, String description, DocumentTypeRef documentType, String origin,
      String overrideId, String policyChunkId, List<CheckView> checks) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record CheckView(String kind, String summary, Limit limit) {}

  /** {@code value} is the one in force; {@code unit} is days, businessDays or months (never years). */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Limit(long value, String unit, long pluginValue, String overrideId, String policyChunkId) {}

  static RequirementGroup group(EnrollCheckPlugin plugin, List<RequirementOverride> active) {
    RequirementSet set = plugin.requirements();
    List<RequirementView> out = new ArrayList<>();
    for (Requirement r : set.requirements()) {
      List<CheckView> checks = new ArrayList<>();
      for (int i = 0; i < r.checks().size(); i++) {
        checks.add(check(set, r, i, active));
      }
      out.add(new RequirementView(r.id(), r.description(), type(set, r.documentType()), "PLUGIN", null, null, checks));
    }
    active.stream().filter(o -> o.kind() == RequirementOverride.Kind.ADD)
        .sorted(Comparator.comparingInt(o -> OrgRequirements.number(o.requirementId())))
        .forEach(o -> out.add(new RequirementView(o.requirementId(), o.description(), type(set, o.documentType()),
            "ORG", o.id().toString(), o.policyChunkId(), List.of(new CheckView("presence", MUST_BE_ON_FILE, null)))));
    return new RequirementGroup(plugin.id(), out);
  }

  static final String MUST_BE_ON_FILE = "Must be on file";

  private static DocumentTypeRef type(RequirementSet set, String id) {
    return new DocumentTypeRef(id, set.documentType(id).map(DocumentTypeDef::label).orElse(id));
  }

  /** One check: its summary with the value in force and, when it has a limit, the limit. */
  private static CheckView check(RequirementSet set, Requirement r, int index, List<RequirementOverride> active) {
    CheckSpec c = r.checks().get(index);
    Optional<Tightening.Limit> limit = Tightening.limitOf(r, index);
    if (limit.isEmpty()) {
      return new CheckView(c.kind(), summary(set, c, null), null);
    }
    var applied = active.stream()
        .filter(o -> o.kind() == RequirementOverride.Kind.TIGHTEN && o.requirementId().equals(r.id()))
        .filter(o -> Tightening.effective(set, (OrgRequirement.Tightened) o.change()))
        .filter(o -> Tightening.match(r, (OrgRequirement.Tightened) o.change())
            .map(l -> l.checkIndex() == index).orElse(false))
        .findFirst();
    var l = limit.get();
    if (applied.isEmpty()) {
      return new CheckView(c.kind(), summary(set, c, null),
          new Limit(l.pluginValue(), l.unit(), l.pluginValue(), null, null));
    }
    var o = applied.get();
    return new CheckView(c.kind(), summary(set, c, Tightening.amount(o.value(), l.unit())),
        new Limit(o.value(), l.unit(), l.pluginValue(), o.id().toString(), o.policyChunkId()));
  }

  /** A plain sentence for one check; {@code stricter} replaces the plugin's amount when a change applies. */
  static String summary(RequirementSet set, CheckSpec c, String stricter) {
    var p = c.params();
    return switch (c.kind()) {
      case "presence" -> p.get("anyOf") instanceof List<?> types
          ? "One of these must be on file: " + String.join(" or ", types.stream()
              .map(t -> set.documentType(String.valueOf(t)).map(DocumentTypeDef::label).orElse(String.valueOf(t)))
              .toList())
          : MUST_BE_ON_FILE;
      case "signature" -> "Must be signed";
      case "expiry" -> "No older than " + (stricter != null ? stricter : amount(p.get("validFor"), p.get("unit")));
      case "deadline" -> "Within " + (stricter != null ? stricter : amount(p.get("within"), p.get("unit")))
          + (p.get("after") instanceof String after ? " after the " + field(set, after) : "");
      case "consistency" -> p.get("fields") instanceof List<?> fields && !fields.isEmpty()
          ? "Must match across documents: " + String.join(", ", fields.stream()
              .map(f -> field(set, String.valueOf(f))).toList())
          : "Must match across documents";
      default -> c.kind();
    };
  }

  private static String amount(Object value, Object unit) {
    return value instanceof Number n && unit instanceof String u ? Tightening.amount(n.longValue(), u)
        : String.valueOf(value);
  }

  /** An applicant field's label, or a field id in plain words ("issueDate" → "issue date"). */
  static String field(RequirementSet set, String id) {
    return set.applicantFields().stream().filter(f -> f.id().equals(id)).findFirst()
        .map(f -> f.label().toLowerCase(Locale.ROOT))
        .orElseGet(() -> id.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').replace('-', ' ')
            .toLowerCase(Locale.ROOT));
  }
}
