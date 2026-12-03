package org.enrollcheck.testkit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;

/**
 * PX-01: a plugin depends only on enrollcheck-plugin-api; its tests may also use this testkit. No plugin
 * class, main or test, may touch {@code org.enrollcheck.core..}.
 */
public final class PluginBoundaryRules {

  /** Main and test classes: never the core. */
  public static final ArchRule NO_CORE = noClasses()
      .that().resideInAPackage("org.enrollcheck.plugin..")
      .should().dependOnClassesThat().resideInAPackage("org.enrollcheck.core..")
      .because("plugins attach only through enrollcheck-plugin-api (PX-01)");

  /** Main classes only: not the testkit either (it is a test-scope dependency). */
  public static final ArchRule MAIN_NOT_TESTKIT = noClasses()
      .that().resideInAPackage("org.enrollcheck.plugin..")
      .should().dependOnClassesThat().resideInAPackage("org.enrollcheck.testkit..")
      .because("enrollcheck-plugin-testkit is a test-scope dependency (PX-01)")
      .allowEmptyShould(true);

  private PluginBoundaryRules() {}

  /** Checks both rules on every class of the plugin package, e.g. {@code "org.enrollcheck.plugin.stub"}. */
  public static void check(String pluginPackage) {
    NO_CORE.check(new ClassFileImporter().importPackages(pluginPackage));
    MAIN_NOT_TESTKIT.check(new ClassFileImporter()
        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
        .importPackages(pluginPackage));
  }

  /** For a self-test: {@link #NO_CORE} on the given classes only. */
  public static void checkNoCore(JavaClasses classes) {
    NO_CORE.check(classes);
  }

  /** For a self-test: {@link #MAIN_NOT_TESTKIT} on the given classes only. */
  public static void checkMainNotTestkit(JavaClasses classes) {
    MAIN_NOT_TESTKIT.check(classes);
  }
}
