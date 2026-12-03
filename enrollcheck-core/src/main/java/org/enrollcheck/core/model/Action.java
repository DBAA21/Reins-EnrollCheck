package org.enrollcheck.core.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * An outbound step built from VERIFIED findings, such as a reminder email (SPEC section 2). {@code
 * outboxFile} is set once the action has been EXECUTED (FR-18).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Action(
    String actionId,
    String actionType,
    String recipientRole,
    String draft,
    List<String> findingIds,
    ActionStatus status,
    String decidedBy,
    String outboxFile) {

  public Action {
    Objects.requireNonNull(actionId, "actionId");
    Objects.requireNonNull(actionType, "actionType");
    Objects.requireNonNull(draft, "draft");
    Objects.requireNonNull(status, "status");
    findingIds = List.copyOf(findingIds);
  }

  /** An action that has not run. */
  public Action(String actionId, String actionType, String recipientRole, String draft, List<String> findingIds,
      ActionStatus status, String decidedBy) {
    this(actionId, actionType, recipientRole, draft, findingIds, status, decidedBy, null);
  }

  /** The same action with a person's edited draft (FR-19). */
  public Action withDraft(String newDraft) {
    return new Action(actionId, actionType, recipientRole, newDraft, findingIds, status, decidedBy, outboxFile);
  }

  public Action withStatus(ActionStatus newStatus, String by) {
    return new Action(actionId, actionType, recipientRole, draft, findingIds, newStatus, by, outboxFile);
  }

  /** EXECUTED, with where its output went. */
  public Action executed(String file) {
    return new Action(actionId, actionType, recipientRole, draft, findingIds, ActionStatus.EXECUTED, decidedBy, file);
  }
}
