package org.enrollcheck.app.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpendLedgerTest {

  @TempDir Path tmp;

  @Test
  void accumulatesAcrossRuns() throws Exception {
    Path f = tmp.resolve("eval/spend.json");
    assertThat(SpendLedger.load(f).totalUsd()).isZero();
    SpendLedger.load(f).record("r1", 1.25, "t1");
    SpendLedger.load(f).record("r2", 0.5, "t2");
    assertThat(SpendLedger.load(f).totalUsd()).isEqualTo(1.75);
  }
}
