package org.enrollcheck.core;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Checks that Akka 2.6.21 runs on the build JDK (DECISIONS: Java 21 target). */
class AkkaRuntimeTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  record Ping(ActorRef<String> replyTo) {}

  @Test
  void typedActorRepliesToProbe() {
    Behavior<Ping> echo = Behaviors.receiveMessage(ping -> {
      ping.replyTo().tell("pong");
      return Behaviors.same();
    });
    ActorRef<Ping> ref = testKit.spawn(echo);
    TestProbe<String> probe = testKit.createTestProbe();
    ref.tell(new Ping(probe.getRef()));
    probe.expectMessage("pong");
  }
}
