package org.enrollcheck.core.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

/**
 * One logged step of a session. {@code seq} strictly increases within a session (FR-21). LLM events
 * carry latency and tokens; other events leave them null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrajectoryEvent(
    String sessionId,
    long seq,
    Instant timestamp,
    String actor,
    EventType eventType,
    Map<String, Object> payload,
    Long latencyMs,
    Long inputTokens,
    Long outputTokens) {}
