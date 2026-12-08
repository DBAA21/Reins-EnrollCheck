package org.enrollcheck.core.store;

import java.util.Objects;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.requirements.OrgRequirements;

/**
 * What a review needs from its organization, read together before a packet is created (DECISIONS "Lines S and R"):
 * the policy passages (KL-03) and the requirement changes (KL-04, KL-05) of one plugin, from one consistent read.
 */
public record ReviewSnapshot(OrgKnowledge knowledge, OrgRequirements requirements) {

  public static final ReviewSnapshot NONE = new ReviewSnapshot(OrgKnowledge.NONE, OrgRequirements.NONE);

  public ReviewSnapshot {
    Objects.requireNonNull(knowledge, "knowledge");
    Objects.requireNonNull(requirements, "requirements");
  }
}
