package org.enrollcheck.web;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.enrollcheck.core.approval.ApprovalStore;
import org.junit.jupiter.api.Test;

/**
 * TI-01 (review finding 14): the approval store's one cross-organization read, {@code unfinished()}, is the
 * ApprovalActor's reload; no web class calls it, and controllers never reach the approval store itself.
 */
class ApprovalBoundaryTest {

  private static final com.tngtech.archunit.core.domain.JavaClasses WEB = new ClassFileImporter()
      .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("org.enrollcheck.web");

  @Test
  void noWebClassReadsEveryOrganizationsRequests() {
    noClasses().should().callMethodWhere(new DescribedPredicate<JavaMethodCall>("the target is ApprovalStore.unfinished") {
      @Override
      public boolean test(JavaMethodCall call) {
        return call.getName().equals("unfinished") && call.getTargetOwner().isAssignableTo(ApprovalStore.class);
      }
    }).check(WEB);
  }

  @Test
  void controllersReachRequestsOnlyThroughTheOrgScopedRepository() {
    noClasses().that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
        .should().dependOnClassesThat().belongToAnyOf(ApprovalStore.class)
        .check(WEB);
  }
}
