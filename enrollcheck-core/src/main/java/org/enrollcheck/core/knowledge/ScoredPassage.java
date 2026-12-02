package org.enrollcheck.core.knowledge;

import org.enrollcheck.core.spi.Passage;

/** A retrieved passage and its score (higher is more relevant). */
public record ScoredPassage(Passage passage, double score) {}
