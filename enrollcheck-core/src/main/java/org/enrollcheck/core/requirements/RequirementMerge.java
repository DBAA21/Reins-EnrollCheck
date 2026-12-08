package org.enrollcheck.core.requirements;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;

/**
 * A plugin's requirements with one organization's changes applied (KL-04, KL-05). Pure. Plugin requirements keep
 * their order, appliesWhen and citations; a tightened check gets the stricter value (in the organization's unit, so a
 * validity in years becomes months) and its requirement's description says so. A tightened value applies only while
 * it is lower than the plugin's current value, so a later stricter plugin release always wins and a change can never
 * loosen anything; one that no longer matches a check (stale) is skipped. Added requirements follow, in number order:
 * presence of their document type, always applicable, citing their policy passage.
 */
public final class RequirementMerge {

  private RequirementMerge() {}

  /**
   * The merged set; per requirement and check index, the policy passage a tightened check also cites; and the
   * changes that were applied.
   */
  public record Merged(RequirementSet set, Map<String, Map<Integer, String>> extraCitations,
      List<OrgRequirement> applied) {

    /** The policy passage the {@code checkIndex}-th check of {@code requirementId} cites besides the requirement's. */
    public List<String> extraCitations(String requirementId, int checkIndex) {
      String id = extraCitations.getOrDefault(requirementId, Map.of()).get(checkIndex);
      return id == null ? List.of() : List.of(id);
    }
  }

  /** With no changes, {@code set} itself. */
  public static Merged apply(RequirementSet set, OrgRequirements changes) {
    if (changes.isEmpty()) {
      return new Merged(set, Map.of(), List.of());
    }
    List<OrgRequirement> applied = new ArrayList<>();
    Map<String, Map<Integer, String>> extra = new LinkedHashMap<>();
    List<Requirement> out = new ArrayList<>();
    for (Requirement r : set.requirements()) {
      List<CheckSpec> checks = new ArrayList<>(r.checks());
      List<String> notes = new ArrayList<>();
      for (OrgRequirement c : changes.changes()) {
        if (!(c instanceof OrgRequirement.Tightened t) || !t.requirementId().equals(r.id())) {
          continue;
        }
        var limit = Tightening.match(r, t);
        if (limit.isEmpty() || t.value() < Tightening.MINIMUM || t.value() >= limit.get().pluginValue()) {
          continue; // stale or superseded: the plugin's value applies
        }
        int i = limit.get().checkIndex();
        if (extra.getOrDefault(r.id(), Map.of()).containsKey(i)) {
          continue; // one change per check; the store allows only one anyway
        }
        Map<String, Object> params = new LinkedHashMap<>(checks.get(i).params());
        params.put(t.checkKind().equals("expiry") ? "validFor" : "within", t.value());
        params.put("unit", limit.get().unit());
        checks.set(i, new CheckSpec(checks.get(i).kind(), params));
        extra.computeIfAbsent(r.id(), k -> new LinkedHashMap<>()).put(i, t.policyChunkId());
        notes.add((t.checkKind().equals("expiry") ? "valid for " : "within ")
            + Tightening.amount(t.value(), limit.get().unit()) + " (checklist: "
            + Tightening.amount(limit.get().pluginValue(), limit.get().unit()) + ")");
        applied.add(t);
      }
      if (notes.isEmpty()) {
        out.add(r);
      } else {
        out.add(new Requirement(r.id(), stricter(r.description(), notes), r.documentType(), r.appliesWhen(), checks,
            r.citations()));
      }
    }
    changes.changes().stream()
        .filter(c -> c instanceof OrgRequirement.Added)
        .map(c -> (OrgRequirement.Added) c)
        .sorted(Comparator.comparingInt(a -> OrgRequirements.number(a.requirementId())))
        .forEach(a -> {
          out.add(new Requirement(a.requirementId(), a.description(), a.documentType(), new AppliesWhen.Always(),
              List.of(new CheckSpec("presence", Map.of())), List.of(a.policyChunkId())));
          applied.add(a);
        });
    var merged = new RequirementSet(set.pluginId(), set.displayName(), set.applicantFields(), set.documentTypes(), out,
        set.sensitiveFields(), set.applicantRole());
    Map<String, Map<Integer, String>> frozen = new LinkedHashMap<>();
    extra.forEach((k, v) -> frozen.put(k, Map.copyOf(v)));
    return new Merged(merged, Map.copyOf(frozen), List.copyOf(applied));
  }

  /** The plugin's description, then what the organization made stricter. */
  static String stricter(String description, List<String> notes) {
    String base = description.strip();
    if (!base.endsWith(".")) {
      base = base + ".";
    }
    return base + " Your organization's policy is stricter: " + String.join("; ", notes) + ".";
  }
}
