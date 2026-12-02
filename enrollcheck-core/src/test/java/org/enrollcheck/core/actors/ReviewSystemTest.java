package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.typed.javadsl.AskPattern;
import akka.cluster.MemberStatus;
import akka.cluster.typed.Cluster;
import com.typesafe.config.ConfigFactory;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** D8 (SPEC section 7): the system starts with the cluster config and reviews through the singleton proxy. */
class ReviewSystemTest {

  @TempDir Path out;

  @Test
  void reviewsAPacketThroughTheSingletonProxy() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = ReviewerScripts.happyPath(packet);
    var deps = new SessionDeps(llm, InMemoryKnowledgeStore::new, TestSettings.create(out), Clock.systemUTC(),
        Duration.ofMillis(10), JudgeActor::stub);
    try (var rs = ReviewSystem.start("enrollcheck-test", ConfigFactory.load(),
        new PluginRegistry(List.of(new FakePlugin())), deps, ScriptedApprover.rejecting())) {

      var result = AskPattern.<ReviewSupervisor.Command, ReviewSupervisor.SubmitResult>ask(rs.supervisor(),
              r -> new ReviewSupervisor.SubmitPacket(packet, r), Duration.ofSeconds(20), rs.system().scheduler())
          .toCompletableFuture().get(25, TimeUnit.SECONDS);

      assertThat(rs.system().settings().config().getString("akka.actor.provider")).isEqualTo("cluster");
      assertThat(Cluster.get(rs.system()).selfMember().status()).isEqualTo(MemberStatus.up());
      assertThat(result).isInstanceOfSatisfying(ReviewSupervisor.ReviewDone.class,
          d -> assertThat(d.report().status()).isEqualTo(SessionStatus.COMPLETED));
      // FR-06: the session stopped itself; only the singleton's long-lived children remain.
      var probe = AskPattern.<ReviewSupervisor.Command, Integer>ask(rs.supervisor(),
          ReviewSupervisor.ActiveSessions::new, Duration.ofSeconds(5), rs.system().scheduler());
      long until = System.nanoTime() + 3_000_000_000L;
      int active = probe.toCompletableFuture().get(5, TimeUnit.SECONDS);
      while (active > 0 && System.nanoTime() < until) {
        Thread.sleep(50);
        active = AskPattern.<ReviewSupervisor.Command, Integer>ask(rs.supervisor(),
            ReviewSupervisor.ActiveSessions::new, Duration.ofSeconds(5), rs.system().scheduler())
            .toCompletableFuture().get(5, TimeUnit.SECONDS);
      }
      assertThat(active).isZero();
    }
  }
}
