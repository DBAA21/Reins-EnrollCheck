package org.enrollcheck.web;

import java.util.Comparator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/plugins: the domains the signed-in user's organization enabled, with display names, applicant fields and
 * document types (UI-01, PI-01).
 */
@RestController
@RequestMapping("/api/plugins")
public class PluginController {

  private final ReviewService reviews;
  private final WebSettings web;
  private final org.enrollcheck.core.store.OrganizationStore orgs;

  public PluginController(ReviewService reviews, WebSettings web, org.enrollcheck.core.store.OrganizationStore orgs) {
    this.reviews = reviews;
    this.web = web;
    this.orgs = orgs;
  }

  @GetMapping
  public List<ApiViews.Plugin> list(java.security.Principal principal) {
    var enabled = orgs.enabledPlugins(CurrentOrg.of(principal));
    return reviews.registry().ids().stream().filter(enabled::contains).sorted(Comparator.naturalOrder())
        .map(id -> ApiViews.plugin(reviews.registry().find(id).orElseThrow(), web))
        .toList();
  }
}
