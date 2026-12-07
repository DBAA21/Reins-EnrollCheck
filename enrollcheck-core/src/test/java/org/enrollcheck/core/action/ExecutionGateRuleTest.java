package org.enrollcheck.core.action;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.Test;

/**
 * Review finding 16: the waiting session and the durable ApprovalActor both run actions, through one gate. Nothing
 * but {@link ExecutionGate} calls {@link ActionExecutor#execute}.
 */
class ExecutionGateRuleTest {

  static final ArchRule ONLY_THE_GATE_EXECUTES = noClasses()
      .that().doNotHaveFullyQualifiedName(ExecutionGate.class.getName())
      .should().callMethodWhere(new DescribedPredicate<JavaMethodCall>("the target is ActionExecutor.execute") {
        @Override
        public boolean test(JavaMethodCall call) {
          return call.getName().equals("execute") && call.getTargetOwner().isAssignableTo(ActionExecutor.class);
        }
      });

  @Test
  void onlyTheGateCallsTheExecutor() {
    ONLY_THE_GATE_EXECUTES.check(new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
        .importPackages("org.enrollcheck.core"));
  }

  /** The rule does catch a direct call. */
  @Test
  void theRuleCatchesADirectCall() {
    var classes = new ClassFileImporter().importClasses(DirectCaller.class, ActionExecutor.class);
    assertThatThrownBy(() -> ONLY_THE_GATE_EXECUTES.check(classes)).isInstanceOf(AssertionError.class)
        .hasMessageContaining("DirectCaller");
  }

  static final class DirectCaller {
    String run(ActionExecutor e) throws java.io.IOException {
      return e.execute(OrgId.DEVELOPER, "s", "p", null);
    }
  }

  private static final Action APPROVED =
      new Action("a1", "reminder_email", "holder", "draft", List.of("f1"), ActionStatus.APPROVED, "dana");

  @Test
  void theGateRefusesAnActionThatIsNotApprovedOrNotListed() {
    ActionExecutor never = (o, s, p, a) -> {
      throw new AssertionError("must not run");
    };
    assertThatThrownBy(() -> ExecutionGate.execute(never, OrgId.DEVELOPER, "s", "p",
        APPROVED.withStatus(ActionStatus.PENDING_APPROVAL, null), Set.of("reminder_email")))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("not APPROVED");
    assertThatThrownBy(() -> ExecutionGate.execute(never, OrgId.DEVELOPER, "s", "p", APPROVED, Set.of()))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("not listed");
  }

  /** Review finding 3: an action already in the outbox answers its existing reference; nothing runs again. */
  @Test
  void anActionAlreadyRunAnswersItsExistingReference() throws Exception {
    var data = new org.enrollcheck.core.store.InMemoryPacketData();
    var executor = new org.enrollcheck.core.store.OutboxStoreExecutor(data, java.time.Clock.systemUTC());
    OrgId org = OrgId.random();
    String first = ExecutionGate.execute(executor, org, "s", "p", APPROVED, Set.of("reminder_email"));
    String again = ExecutionGate.execute(executor, org, "s", "p", APPROVED, Set.of("reminder_email"));
    assertThat(again).isEqualTo(first);
    assertThat(data.messages(org)).hasSize(1);
  }

  /** An insert that committed although its caller saw "already in the outbox" is found again, not an error. */
  @Test
  void aLostRaceIsResolvedByTheExistingEntry() throws Exception {
    ActionExecutor racing = new ActionExecutor() {
      int lookups;

      @Override
      public String execute(OrgId o, String s, String p, Action a) {
        throw new IllegalStateException("action a1 is already in the outbox");
      }

      @Override
      public Optional<String> existing(OrgId o, String actionId) {
        return lookups++ == 0 ? Optional.empty() : Optional.of("outbox:earlier");
      }
    };
    assertThat(ExecutionGate.execute(racing, OrgId.DEVELOPER, "s", "p", APPROVED, Set.of("reminder_email")))
        .isEqualTo("outbox:earlier");
  }
}
