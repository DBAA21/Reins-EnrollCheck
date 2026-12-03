package org.enrollcheck.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.net.URISyntaxException;
import java.nio.file.Path;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.plugin.tiny.TinyPlugin;
import org.enrollcheck.plugin.violator.UsesCore;
import org.enrollcheck.plugin.violator.UsesTestkit;
import org.junit.jupiter.api.Test;

class PluginTestKitTest {

  private final TinyPlugin plugin = new TinyPlugin();

  private static Path packet(String name) throws URISyntaxException {
    return Path.of(PluginTestKitTest.class.getClassLoader().getResource("packets/" + name).toURI());
  }

  @Test
  void runRulesPassesWhenTheDocumentIsThere() throws Exception {
    var facts = PacketFacts.withoutExtraction(PluginTestKit.loadPacket(packet("complete")));
    assertThat(PluginTestKit.runRules(plugin, facts)).singleElement().satisfies(c -> {
      assertThat(c.ruleId()).isEqualTo("T-01:presence");
      assertThat(c.outcome()).isEqualTo(Outcome.PASS);
      assertThat(c.findings()).isEmpty();
    });
  }

  @Test
  void runRulesReportsAMissingDocumentWithItsCitation() throws Exception {
    var facts = PacketFacts.withoutExtraction(PluginTestKit.loadPacket(packet("missing")));
    assertThat(PluginTestKit.ruleFindings(plugin, facts)).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.requirementId()).isEqualTo("T-01");
      assertThat(f.citations()).singleElement().satisfies(c -> assertThat(c.section()).isEqualTo("1 Proof"));
    });
  }

  @Test
  void loadPacketRejectsAFolderWithoutAManifest() {
    assertThatThrownBy(() -> PluginTestKit.loadPacket(Path.of("does-not-exist")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void reviewOfflineRunsTheWholeSessionAndVerifiesTheMissingDocument() throws Exception {
    var run = PluginTestKit.reviewOffline(plugin, packet("missing"));
    assertThat(run.status()).isEqualTo("COMPLETED");
    assertThat(run.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.status()).isEqualTo("VERIFIED");
    });
    assertThat(run.trajectory()).exists();
  }

  @Test
  void theBoundaryRuleCatchesAPluginClassThatUsesTheCore() {
    assertThat(UsesCore.class.getPackageName()).startsWith("org.enrollcheck.plugin.");
    var classes = new ClassFileImporter().importClasses(UsesCore.class);
    assertThatThrownBy(() -> PluginBoundaryRules.checkNoCore(classes)).isInstanceOf(AssertionError.class);
  }

  @Test
  void theMainClassRuleCatchesAPluginClassThatUsesTheTestkit() {
    var classes = new ClassFileImporter().importClasses(UsesTestkit.class);
    assertThatThrownBy(() -> PluginBoundaryRules.checkMainNotTestkit(classes)).isInstanceOf(AssertionError.class);
    PluginBoundaryRules.checkNoCore(classes);
  }

  @Test
  void theBoundaryRulesAcceptAPluginClassThatUsesOnlyTheApi() {
    var classes = new ClassFileImporter().importClasses(TinyPlugin.class);
    PluginBoundaryRules.checkNoCore(classes);
    PluginBoundaryRules.checkMainNotTestkit(classes);
  }

  /** check() imports the package itself: it fails on the violator package and passes on the clean one. */
  @Test
  void checkImportsThePluginPackage() {
    assertThatThrownBy(() -> PluginBoundaryRules.check("org.enrollcheck.plugin.violator"))
        .isInstanceOf(AssertionError.class);
    PluginBoundaryRules.check("org.enrollcheck.plugin.tiny");
  }
}
