package org.enrollcheck.app.eval;

import org.enrollcheck.core.model.FindingType;

/** One labeled issue from expected.json (SPEC section 9). {@code documentId} is null when the label names none. */
public record ExpectedIssue(String requirementId, FindingType type, String documentId) {}
