package org.enrollcheck.web;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Live review progress (UI-04): each packet's current phase, and the browsers following it over server-sent
 * events. Events arrive on an Akka thread; that thread only updates the map, and every send runs on this class's
 * own thread, so a slow browser never holds up a session (NFR-05).
 */
@Component
public class PacketProgress implements DisposableBean {

  /** A phase change, as sent to the browser: {@code event: phase}, {@code data: {"phase": "CHECKING"}}. */
  public record Phase(String phase) {}

  private final Map<String, String> phases = new ConcurrentHashMap<>();
  private final Map<String, List<SseEmitter>> followers = new ConcurrentHashMap<>();
  private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "enrollcheck-web-sse");
    t.setDaemon(true);
    return t;
  });

  /** The packet's phase while its review runs, if one has been seen. */
  public Optional<String> phase(String packetId) {
    return Optional.ofNullable(phases.get(packetId));
  }

  /** A review is starting (or starting again). */
  public void start(String packetId) {
    update(packetId, ReviewPhases.READING, true);
  }

  /** Called on an Akka thread for every audit-log event of the packet's session. */
  public void onEvent(String packetId, TrajectoryEvent event) {
    String current = phases.getOrDefault(packetId, ReviewPhases.READING);
    update(packetId, ReviewPhases.next(current, event), false);
  }

  /** The review ended without a SESSION_COMPLETED event (rejected, timed out, server stopping). */
  public void ended(String packetId, boolean ok) {
    update(packetId, ok ? ReviewPhases.DONE : ReviewPhases.FAILED, false);
  }

  private void update(String packetId, String phase, boolean force) {
    String before = phases.put(packetId, phase);
    if (!force && phase.equals(before)) {
      return;
    }
    sender.execute(() -> {
      for (SseEmitter e : followers.getOrDefault(packetId, List.of())) {
        send(packetId, e, phase);
      }
      if (ReviewPhases.isFinal(phase)) {
        List<SseEmitter> done = followers.remove(packetId);
        if (done != null) {
          done.forEach(SseEmitter::complete);
        }
      }
    });
  }

  /**
   * A browser starts following a packet: it gets the current phase at once, then every change. When the review
   * has already ended (or isn't known here), the stream ends after that first message.
   */
  public SseEmitter follow(String packetId, String phaseNow) {
    SseEmitter emitter = new SseEmitter(0L);
    String phase = phases.getOrDefault(packetId, phaseNow);
    boolean live = !ReviewPhases.isFinal(phase);
    if (live) {
      List<SseEmitter> list = followers.computeIfAbsent(packetId, k -> new CopyOnWriteArrayList<>());
      list.add(emitter);
      emitter.onCompletion(() -> list.remove(emitter));
      emitter.onTimeout(() -> list.remove(emitter));
      emitter.onError(t -> list.remove(emitter));
    }
    sender.execute(() -> {
      send(packetId, emitter, phases.getOrDefault(packetId, phase));
      if (!live || ReviewPhases.isFinal(phases.getOrDefault(packetId, phase))) {
        emitter.complete();
      }
    });
    return emitter;
  }

  private void send(String packetId, SseEmitter emitter, String phase) {
    try {
      emitter.send(SseEmitter.event().name("phase").data(new Phase(phase)));
    } catch (IOException | IllegalStateException e) {
      List<SseEmitter> list = followers.get(packetId);
      if (list != null) {
        list.remove(emitter);
      }
    }
  }

  /** DR-16: forgets these packets' phases and ends their followers' streams (their organization is being deleted). */
  public void forget(java.util.Collection<String> packetIds) {
    for (String id : packetIds) {
      phases.remove(id);
      List<SseEmitter> list = followers.remove(id);
      if (list != null) {
        sender.execute(() -> list.forEach(SseEmitter::complete));
      }
    }
  }

  /** Whether a phase is held for the packet. For tests. */
  boolean holds(String packetId) {
    return phases.containsKey(packetId);
  }

  @Override
  public void destroy() {
    followers.values().forEach(list -> list.forEach(SseEmitter::complete));
    sender.shutdown();
  }
}
