package org.enrollcheck.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.junit.jupiter.api.Test;

class ConsoleApproverTest {

  private static final Action ACTION =
      new Action("a1", "reminder_email", "applicant", "Please send proof of address.", List.of("f1"),
          ActionStatus.PENDING_APPROVAL, null);

  private static Decision decide(String input, ByteArrayOutputStream shown) throws Exception {
    try (var approver = new ConsoleApprover(new BufferedReader(new StringReader(input)), new PrintStream(shown), "sam")) {
      return approver.decide("p-1", ACTION).toCompletableFuture().get(5, TimeUnit.SECONDS);
    }
  }

  @Test
  void approveShowsTheFullDraftFirst() throws Exception {
    var shown = new ByteArrayOutputStream();
    var d = decide("maybe\napprove\n", shown);
    assertThat(d).isEqualTo(Decision.approved("sam"));
    assertThat(shown.toString()).contains("Please send proof of address.").contains("Please type approve or reject.");
  }

  @Test
  void rejectNeedsAReason() throws Exception {
    var d = decide("reject\n\n  wrong recipient \n", new ByteArrayOutputStream());
    assertThat(d).isEqualTo(Decision.rejected("sam", "wrong recipient"));
  }

  @Test
  void endOfInputIsAnErrorNotAnApproval() {
    assertThatThrownBy(() -> decide("", new ByteArrayOutputStream()))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasMessageContaining("input ended");
  }
}
