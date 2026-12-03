package org.enrollcheck.testkit;

/** The rule and regulation passage a finding cites. */
public record CitationRef(String ruleId, String chunkId, String section) {}
