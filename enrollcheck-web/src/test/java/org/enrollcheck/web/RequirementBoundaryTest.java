package org.enrollcheck.web;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * TI-01 for organization requirements (KL-04, KL-05): controllers reach requirement changes only through the
 * org-scoped RequirementRepository (via RequirementService), never through a requirement store or its
 * implementations.
 */
class RequirementBoundaryTest {

  @Test
  void controllersReachRequirementChangesOnlyThroughTheRepository() {
    noClasses().that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
        .should().dependOnClassesThat().belongToAnyOf(org.enrollcheck.core.store.RequirementStore.class,
            org.enrollcheck.store.PgRequirementStore.class, org.enrollcheck.core.store.InMemoryRequirementData.class)
        .check(new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("org.enrollcheck.web"));
  }
}
