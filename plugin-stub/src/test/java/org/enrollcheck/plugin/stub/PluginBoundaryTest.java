package org.enrollcheck.plugin.stub;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

/**
 * SPEC section 4: a plugin uses only the core's public plugin API: the spi package, plus the
 * immutable value types in model (Evidence, FindingType, ...) that spi signatures use.
 */
class PluginBoundaryTest {

  private static final ArchRule ONLY_SPI_AND_MODEL = noClasses()
      .that().resideInAPackage("org.enrollcheck.plugin..")
      .should().dependOnClassesThat(resideInAPackage("org.enrollcheck.core..")
          .and(not(resideInAnyPackage("org.enrollcheck.core.spi..", "org.enrollcheck.core.model.."))));

  @Test
  void pluginUsesOnlySpiAndModel() {
    ONLY_SPI_AND_MODEL.check(new ClassFileImporter()
        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
        .importPackages("org.enrollcheck.plugin"));
  }

  /** The rule itself must catch a violation: this test class uses core.plugin and core.requirements. */
  @Test
  void ruleCatchesAViolation() {
    var withTests = new ClassFileImporter().importClasses(LibraryCardPluginTest.class);
    assertThatThrownBy(() -> ONLY_SPI_AND_MODEL.check(withTests)).isInstanceOf(AssertionError.class);
  }
}
