package org.enrollcheck.core.requirements;

import java.util.List;
import java.util.Map;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.core.store.OrgId;

/** Requirement changes for the core tests of KL-04 and KL-05. */
final class OrgRequirementFixtures {

  static final OrgId ORG = OrgId.of("00000000-0000-0000-0000-0000000000a1");
  static final String POLICY = "policy:doc-a#1";

  private OrgRequirementFixtures() {}

  static OrgRequirement.Tightened tighten(String requirementId, String kind, String field, String unit, long value) {
    String normalized = unit.equals("years") ? "months" : unit;
    return new OrgRequirement.Tightened("t-" + requirementId + "-" + value, requirementId, kind, field, unit,
        normalized, value, POLICY);
  }

  static OrgRequirement.Added add(int n, String documentType) {
    return new OrgRequirement.Added("a-" + n, OrgRequirements.orgId(n), "Our own form on file", documentType, POLICY);
  }

  static OrgRequirements changes(String pluginId, OrgRequirement... changes) {
    return OrgRequirements.of(ORG, pluginId, List.of(changes));
  }

  /** A set with one expiry check in years (H5): valid for 2 years from the issue date. */
  static RequirementSet years() {
    return new RequirementSet("fake-years", List.of(new DocumentTypeDef("form", "Request form", List.of("issueDate"))),
        List.of(new Requirement("FY-01", "Request form issued within the last 2 years", "form",
            new AppliesWhen.Always(), List.of(new CheckSpec("presence", Map.of()),
                new CheckSpec("expiry", Map.of("field", "issueDate", "validFor", 2, "unit", "years"))),
            List.of("rules#years"))));
  }
}
