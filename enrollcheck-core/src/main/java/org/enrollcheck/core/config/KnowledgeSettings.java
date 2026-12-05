package org.enrollcheck.core.config;

import com.typesafe.config.Config;
import java.time.Duration;

/**
 * Typed view of {@code enrollcheck.knowledge} (reference.conf): organization knowledge indexing (DR-12, KL-01) and
 * how many policy passages a review's retrieval adds (KL-03).
 *
 * @param pollInterval how often the indexer looks for work when nobody wakes it
 * @param indexTimeout one indexing attempt; a slower one ends FAILED, without retry (owner decision)
 * @param staleClaimAfter an INDEXING or REMOVING claim older than this belongs to an indexer that died; it is claimed
 *     again. Must be later than {@code indexTimeout}, so a live attempt is never claimed twice
 * @param maxAttempts indexing attempts (claims) before a transient failure ends FAILED
 * @param retryDelay wait before the first retry; doubled for each further one
 * @param maxPassagesPerDocument a longer document is refused as a whole
 * @param policyPassagesPerReview policy passages a review's retrieval step adds
 */
public record KnowledgeSettings(Duration pollInterval, Duration indexTimeout, Duration staleClaimAfter,
    int maxAttempts, Duration retryDelay, int maxPassagesPerDocument, int policyPassagesPerReview) {

  /** The indexer's own small pool: a slow or stuck document never holds up reviews (review finding 1). */
  public static final String INDEXING_DISPATCHER = "enrollcheck.knowledge-indexing-dispatcher";

  public KnowledgeSettings {
    if (staleClaimAfter.compareTo(indexTimeout) <= 0) {
      throw new IllegalArgumentException("knowledge.stale-claim-after (" + staleClaimAfter
          + ") must be later than knowledge.index-timeout (" + indexTimeout + ")");
    }
    if (maxAttempts < 1 || maxPassagesPerDocument < 1 || policyPassagesPerReview < 0) {
      throw new IllegalArgumentException("knowledge: max-attempts and max-passages-per-document must be at least 1");
    }
  }

  public static KnowledgeSettings from(Config root) {
    Config c = root.getConfig("enrollcheck.knowledge");
    return new KnowledgeSettings(c.getDuration("poll-interval"), c.getDuration("index-timeout"),
        c.getDuration("stale-claim-after"), c.getInt("max-attempts"), c.getDuration("retry-delay"),
        c.getInt("max-passages-per-document"), c.getInt("policy-passages-per-review"));
  }
}
