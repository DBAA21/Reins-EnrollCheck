package org.enrollcheck.core.plugin;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.Test;

/** KL-04: requirement ids starting with ORG- are reserved for requirements an organization adds. */
class PluginRegistryOrgPrefixTest {

  @Test
  void aPluginRequirementWithTheReservedPrefixIsRejected() {
    var sneaky = new FakePlugin() {
      @Override
      public RequirementSet requirements() {
        var base = super.requirements();
        var all = new ArrayList<>(base.requirements());
        all.add(new Requirement("ORG-1", "Posing as an organization's", "id_proof", new AppliesWhen.Always(),
            List.of(), List.of()));
        return new RequirementSet(base.pluginId(), base.displayName(), base.applicantFields(), base.documentTypes(),
            all, base.sensitiveFields(), base.applicantRole());
      }
    };
    assertThatThrownBy(() -> new PluginRegistry(List.of(sneaky)))
        .hasMessageContaining("requirement ORG-1 uses the reserved prefix ORG-");
  }
}
