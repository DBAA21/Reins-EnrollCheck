package org.enrollcheck.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.core.requirements.Tightening;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.RequirementStore;
import org.springframework.stereotype.Service;

/**
 * Organization requirement changes (KL-04, KL-05): an Org admin adds a requirement (a document of one of the
 * checklist's types must be on file) or makes a check's limit stricter, citing one of the organization's own READY
 * policy passages; undoing a change restores the checklist's value for new reviews. Only ADD and TIGHTEN exist: no
 * change can remove or loosen a checklist's requirement (KL-05), and the request is read strictly (review M1).
 */
@Service
public class RequirementService {

  static final String NOT_A_CHANGE = "Organizations can add a requirement or make one stricter. They can't remove or "
      + "loosen the checklist's requirements.";
  static final String CHECKLIST_OFF = "That checklist isn't turned on for your organization. Turn it on in Admin → "
      + "Checklists first.";
  static final String CHOOSE_PASSAGE = "Choose one of your policy passages.";
  static final String NO_LIMIT = "This check has no limit to change.";
  static final String ALREADY = "This check already has a stricter value. Undo it first.";
  static final String DESCRIBE = "Describe the requirement.";
  static final String ONE_LINE = "Keep the description to one line of at most 200 characters.";
  static final String NO_BRACKETS = "Leave out the < and > characters.";
  static final String CHOOSE_TYPE = "Choose a document type.";
  static final String UNKNOWN_TYPE = "Choose one of this checklist's document types.";
  static final String NO_SUCH_CHANGE = "There is no such requirement change.";
  static final String NOT_UNDERSTOOD = "The request was not understood.";

  /** Owner decision 14: an added requirement's description is one line of at most this many characters. */
  static final int MAX_DESCRIPTION = 200;

  private final RequirementRepository repository;
  private final ReviewService reviews;
  private final OrganizationStore orgs;

  public RequirementService(RequirementRepository repository, ReviewService reviews, OrganizationStore orgs) {
    this.repository = repository;
    this.reviews = reviews;
    this.orgs = orgs;
  }

  /** One group per checklist the organization turned on, in the order of their ids. */
  public List<RequirementViews.RequirementGroup> list(OrgId orgId) {
    var enabled = orgs.enabledPlugins(orgId);
    List<RequirementViews.RequirementGroup> out = new ArrayList<>();
    reviews.registry().ids().stream().sorted().filter(enabled::contains).forEach(id -> {
      EnrollCheckPlugin plugin = reviews.registry().find(id).orElseThrow();
      out.add(RequirementViews.group(plugin, repository.active(orgId, id)));
    });
    return out;
  }

  /** Saves one change and answers its id. */
  public String change(OrgId orgId, String user, JsonNode body) {
    if (body == null || !body.isObject()) {
      throw new InvalidInputException(List.of(NOT_UNDERSTOOD));
    }
    String type = text(body, "type").orElse("");
    if (!type.equals("ADD") && !type.equals("TIGHTEN")) {
      throw new InvalidInputException(List.of(NOT_A_CHANGE));
    }
    EnrollCheckPlugin plugin = text(body, "pluginId").flatMap(id -> reviews.registry().find(id))
        .filter(p -> orgs.enabledPlugins(orgId).contains(p.id()))
        .orElseThrow(() -> new InvalidInputException(List.of(CHECKLIST_OFF)));
    return type.equals("ADD") ? add(orgId, user, plugin, body) : tighten(orgId, user, plugin, body);
  }

  private String tighten(OrgId orgId, String user, EnrollCheckPlugin plugin, JsonNode body) {
    JsonNode index = body.get("checkIndex");
    if (index == null || !index.isIntegralNumber() || !index.canConvertToInt()) {
      throw new InvalidInputException(List.of(NOT_UNDERSTOOD));
    }
    String requirementId = text(body, "requirementId").orElseThrow(() -> new NotFoundException(NO_LIMIT));
    var set = plugin.requirements();
    var limit = set.requirement(requirementId).flatMap(r -> Tightening.limitOf(r, index.intValue()));
    if (limit.isEmpty()) {
      throw new NotFoundException(NO_LIMIT);
    }
    JsonNode value = body.get("value");
    if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
      throw new InvalidInputException(List.of(Tightening.range(limit.get())));
    }
    var outcome = Tightening.check(set, requirementId, index.intValue(), value.longValue());
    if (outcome instanceof Tightening.Outcome.Refused refused) {
      throw new InvalidInputException(List.of(refused.message()));
    }
    if (!(outcome instanceof Tightening.Outcome.Stricter stricter)) {
      throw new NotFoundException(NO_LIMIT);
    }
    String chunk = text(body, "policyChunkId").orElseThrow(() -> new InvalidInputException(List.of(CHOOSE_PASSAGE)));
    var l = stricter.limit();
    var saved = repository.tighten(new RequirementStore.NewTightening(orgId, plugin.id(), requirementId, l.kind(),
        l.field(), l.pluginUnit(), l.unit(), l.checkIndex(), value.longValue(), l.pluginValue(), chunk, user));
    return id(saved);
  }

  private String add(OrgId orgId, String user, EnrollCheckPlugin plugin, JsonNode body) {
    List<String> problems = new ArrayList<>();
    String description = text(body, "description").map(String::strip).orElse("");
    if (description.isEmpty()) {
      problems.add(DESCRIBE);
    } else if (description.length() > MAX_DESCRIPTION || description.codePoints().anyMatch(Character::isISOControl)) {
      problems.add(ONE_LINE);
    } else if (description.contains("<") || description.contains(">")) {
      // Owner decision 14: an organization's words reach the models' prompts, so nothing in them can look like markup.
      problems.add(NO_BRACKETS);
    }
    var documentType = text(body, "documentType");
    if (documentType.isEmpty()) {
      problems.add(CHOOSE_TYPE);
    } else if (plugin.requirements().documentType(documentType.get()).isEmpty()) {
      problems.add(UNKNOWN_TYPE);
    }
    var chunk = text(body, "policyChunkId");
    if (chunk.isEmpty()) {
      problems.add(CHOOSE_PASSAGE);
    }
    if (!problems.isEmpty()) {
      throw new InvalidInputException(problems);
    }
    var saved = repository.add(new RequirementStore.NewAddition(orgId, plugin.id(), description, documentType.get(),
        chunk.get(), user));
    if (saved instanceof RequirementStore.Saved.TooMany) {
      throw new ConflictException("Your organization has already added " + RequirementStore.MAX_ADDED
          + " requirements to " + plugin.requirements().displayName() + ". Remove one before adding another.");
    }
    return id(saved);
  }

  private static String id(RequirementStore.Saved saved) {
    return switch (saved) {
      case RequirementStore.Saved.Done d -> d.override().id().toString();
      case RequirementStore.Saved.PassageUnusable p -> throw new InvalidInputException(List.of(CHOOSE_PASSAGE));
      case RequirementStore.Saved.AlreadyTightened a -> throw new ConflictException(ALREADY);
      case RequirementStore.Saved.TooMany t -> throw new ConflictException("Too many added requirements.");
    };
  }

  /** Undoes one active change of the organization; another organization's id is not found. */
  public void remove(OrgId orgId, String user, String overrideId) {
    if (!repository.remove(orgId, overrideId, user)) {
      throw new NotFoundException(NO_SUCH_CHANGE);
    }
  }

  /** A text field, present and not blank; never a number or another JSON type (review M1). */
  private static Optional<String> text(JsonNode body, String field) {
    JsonNode n = body.get(field);
    return n != null && n.isTextual() && !n.asText().isBlank() ? Optional.of(n.asText()) : Optional.empty();
  }
}
