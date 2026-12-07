package org.enrollcheck.core.approval;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * TI-01 exception (review finding 14): {@link ApprovalStore#unfinished()} reads every organization's requests. Only the
 * ApprovalActor's reload may call it; everything else reads one organization's.
 */
class ApprovalStoreRuleTest {

  @Test
  void onlyTheApprovalActorReadsEveryOrganizationsRequests() {
    noClasses().that(new DescribedPredicate<JavaClass>("are not the ApprovalActor") {
          @Override
          public boolean test(JavaClass c) {
            return !c.getName().startsWith("org.enrollcheck.core.actors.ApprovalActor");
          }
        })
        .should().callMethodWhere(new DescribedPredicate<JavaMethodCall>("the target is ApprovalStore.unfinished") {
          @Override
          public boolean test(JavaMethodCall call) {
            return call.getName().equals("unfinished") && call.getTargetOwner().isAssignableTo(ApprovalStore.class);
          }
        })
        .check(new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("org.enrollcheck"));
  }
}
