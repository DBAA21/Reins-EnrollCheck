package org.enrollcheck.core.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-18: an approved action becomes one file in the outbox; nothing is sent, nothing is overwritten. */
class OutboxExecutorTest {

  @TempDir Path out;

  static final Action APPROVED = new Action("a1", "reminder_email", "holder", "Dear holder,\nplease send it.",
      List.of("f1", "f2"), ActionStatus.APPROVED, "tester");

  @Test
  void writesOneFileWithTheDraft() throws Exception {
    var outbox = out.resolve("outbox");

    Path file = Path.of(new OutboxExecutor(outbox).execute(org.enrollcheck.core.store.OrgId.DEVELOPER, "s-1", "p-1", APPROVED));

    assertThat(file).isEqualTo(outbox.resolve("s-1-a1.txt"));
    assertThat(Files.list(outbox)).hasSize(1);
    assertThat(Files.readString(file))
        .contains("Action: a1 (reminder_email)", "To: holder", "Packet: p-1", "Findings: f1, f2", "Approved by: tester",
            "never sends")
        .endsWith("Dear holder,\nplease send it.\n");
  }

  @Test
  void neverOverwritesAnEarlierFile() throws Exception {
    var executor = new OutboxExecutor(out);
    executor.execute(org.enrollcheck.core.store.OrgId.DEVELOPER, "s-1", "p-1", APPROVED);

    assertThatThrownBy(() -> executor.execute(org.enrollcheck.core.store.OrgId.DEVELOPER, "s-1", "p-1", APPROVED))
        .isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
  }
}
