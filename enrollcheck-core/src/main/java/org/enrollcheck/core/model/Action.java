package org.enrollcheck.core.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/** An outbound step built from VERIFIED findings, such as a reminder email (SPEC section 2). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Action(
    String actionId,
    String actionType,
    String recipientRole,
    String draft,
    List<String> findingIds,
    ActionStatus status,
    String decidedBy) {

  public Action {
    Objects.requireNonNull(actionId, "actionId");
    Objects.requireNonNull(actionType, "actionType");
    Objects.requireNonNull(draft, "draft");
    Objects.requireNonNull(status, "status");
    findingIds = List.copyOf(findingIds);
  }

  public Action withStatus(ActionStatus newStatus, String by) {
    return new Action(actionId, actionType, recipientRole, draft, findingIds, newStatus, by);
  }
}
