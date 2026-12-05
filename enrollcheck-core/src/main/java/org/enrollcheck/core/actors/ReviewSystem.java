package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.Behaviors;
import akka.cluster.typed.Cluster;
import akka.cluster.typed.ClusterSingleton;
import akka.cluster.typed.Join;
import akka.cluster.typed.SingletonActor;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.plugin.PluginRegistry;

/**
 * D8 (SPEC section 7): a single-node Akka cluster whose ReviewSupervisor runs as a cluster singleton.
 * Callers talk to the singleton through its proxy, {@link #supervisor()}, with AskPattern from outside
 * the actor system. No sharding and no other nodes.
 */
public final class ReviewSystem implements AutoCloseable {

  public static final String CLUSTER_CONFIG = "enrollcheck-cluster.conf";
  public static final String SINGLETON_NAME = "review-supervisor";

  private final ActorSystem<Void> system;
  private final ActorRef<ReviewSupervisor.Command> supervisor;

  private ReviewSystem(ActorSystem<Void> system, ActorRef<ReviewSupervisor.Command> supervisor) {
    this.system = system;
    this.supervisor = supervisor;
  }

  /** Starts the node, joins it to itself, and starts the Supervisor singleton. */
  public static ReviewSystem start(String name, Config appConfig, PluginRegistry registry, SessionDeps deps,
      Approver approver) {
    Config config = ConfigFactory.systemProperties()
        .withFallback(ConfigFactory.parseResources(ReviewSystem.class.getClassLoader(), CLUSTER_CONFIG))
        .withFallback(appConfig)
        .resolve();
    ActorSystem<Void> system = ActorSystem.create(Behaviors.empty(), name, config);
    Cluster cluster = Cluster.get(system);
    cluster.manager().tell(Join.create(cluster.selfMember().address()));
    ActorRef<ReviewSupervisor.Command> proxy = ClusterSingleton.get(system)
        .init(SingletonActor.of(ReviewSupervisor.create(registry, deps, approver), SINGLETON_NAME));
    var review = new ReviewSystem(system, proxy);
    // DR-06: however the shutdown starts (the JVM's hook, or terminate()), new reviews stop first.
    akka.actor.CoordinatedShutdown.get(system).addTask(akka.actor.CoordinatedShutdown.PhaseBeforeServiceUnbind(),
        "stop-accepting-reviews", () -> review.stopAcceptingAsync(Duration.ofSeconds(5)));
    return review;
  }

  /** DR-06: new packets are refused from now on (see {@link ReviewSupervisor.StopAccepting}). */
  public void stopAccepting(Duration wait) throws Exception {
    stopAcceptingAsync(wait).toCompletableFuture().get(wait.toMillis() + 1000, TimeUnit.MILLISECONDS);
  }

  private java.util.concurrent.CompletionStage<akka.Done> stopAcceptingAsync(Duration wait) {
    return akka.actor.typed.javadsl.AskPattern.<ReviewSupervisor.Command, akka.Done>ask(supervisor,
            ReviewSupervisor.StopAccepting::new, wait, system.scheduler())
        .exceptionally(e -> akka.Done.getInstance());
  }

  /** The singleton's proxy. Messages sent before the node is up are buffered by the proxy. */
  public ActorRef<ReviewSupervisor.Command> supervisor() {
    return supervisor;
  }

  public ActorSystem<Void> system() {
    return system;
  }

  /** Leaves the cluster and stops the system, waiting at most {@code wait}. */
  public void shutdown(Duration wait) throws Exception {
    system.terminate();
    system.getWhenTerminated().toCompletableFuture().get(wait.toMillis(), TimeUnit.MILLISECONDS);
  }

  @Override
  public void close() throws Exception {
    shutdown(Duration.ofSeconds(30));
  }
}
