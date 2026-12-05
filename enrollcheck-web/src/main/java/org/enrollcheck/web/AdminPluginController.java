package org.enrollcheck.web;

import java.security.Principal;
import java.util.Comparator;
import java.util.List;
import org.enrollcheck.core.store.OrganizationStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * PI-01: an Org admin turns installed domains on or off for their organization (Org admin only, AC-04). Turning one
 * off stops new packets for it; existing packets, approvals and audit logs stay. Shapes as agreed with the frontend
 * (F2).
 */
@RestController
@RequestMapping("/api/admin/plugins")
public class AdminPluginController {

  public record PluginState(String pluginId, String displayName, boolean enabled) {}

  public record Change(Boolean enabled) {}

  private final ReviewService reviews;
  private final OrganizationStore orgs;

  public AdminPluginController(ReviewService reviews, OrganizationStore orgs) {
    this.reviews = reviews;
    this.orgs = orgs;
  }

  @GetMapping
  public List<PluginState> list(Principal principal) {
    var enabled = orgs.enabledPlugins(CurrentOrg.of(principal));
    return reviews.registry().ids().stream().sorted(Comparator.naturalOrder())
        .map(id -> state(id, enabled.contains(id))).toList();
  }

  @PutMapping("/{pluginId}")
  public PluginState change(@PathVariable("pluginId") String pluginId, @RequestBody(required = false) Change body,
      Principal principal) {
    var orgId = CurrentOrg.of(principal);
    if (reviews.registry().find(pluginId).isEmpty()) {
      throw new NotFoundException("There is no installed checklist " + pluginId + ".");
    }
    if (body == null || body.enabled() == null) {
      throw new InvalidInputException(List.of("Say whether the checklist should be on or off."));
    }
    orgs.setPluginEnabled(orgId, pluginId, body.enabled());
    return state(pluginId, orgs.enabledPlugins(orgId).contains(pluginId));
  }

  private PluginState state(String pluginId, boolean enabled) {
    String name = reviews.registry().find(pluginId).map(p -> p.requirements().displayName()).orElse(pluginId);
    return new PluginState(pluginId, name, enabled);
  }
}
