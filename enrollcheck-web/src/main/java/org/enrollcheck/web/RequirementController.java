package org.enrollcheck.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.security.Principal;
import java.util.List;
import org.enrollcheck.core.util.Json;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * KL-04, KL-05: an Org admin's requirement changes (Org admin only, AC-04; the organization always from the session,
 * never the body, TI-02). Shapes follow the frontend's {@code RequirementGroup} and {@code RequirementChange}.
 */
@RestController
@RequestMapping("/api/admin/requirements")
public class RequirementController {

  public record Saved(String overrideId) {}

  private final RequirementService requirements;

  public RequirementController(RequirementService requirements) {
    this.requirements = requirements;
  }

  @GetMapping
  public List<RequirementViews.RequirementGroup> list(Principal principal) {
    return requirements.list(CurrentOrg.of(principal));
  }

  /**
   * The body is read as a JSON tree as it is (review M1): a number sent as text, or a fraction, is refused, never
   * coerced, and fields other than the change's own (an orgId, say) are ignored.
   */
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Saved change(@RequestBody(required = false) String body, Principal principal) {
    JsonNode tree;
    try {
      tree = body == null ? null : Json.mapper().readTree(body);
    } catch (java.io.IOException e) {
      // The parser's message quotes the body; neither logged nor returned (DR-07).
      throw new InvalidInputException(List.of("The request body is not valid JSON."));
    }
    return new Saved(requirements.change(CurrentOrg.of(principal), SignedInUser.nameOf(principal), tree));
  }

  /** Undo (a stricter value) or Remove (an added requirement): new reviews use the checklist's own again. */
  @DeleteMapping("/{overrideId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable("overrideId") String overrideId, Principal principal) {
    requirements.remove(CurrentOrg.of(principal), SignedInUser.nameOf(principal), overrideId);
  }
}
