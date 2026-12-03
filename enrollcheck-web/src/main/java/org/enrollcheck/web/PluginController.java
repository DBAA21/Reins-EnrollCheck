package org.enrollcheck.web;

import java.util.Comparator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/plugins: installed domains with display names, applicant fields and document types (UI-01). */
@RestController
@RequestMapping("/api/plugins")
public class PluginController {

  private final ReviewService reviews;
  private final WebSettings web;

  public PluginController(ReviewService reviews, WebSettings web) {
    this.reviews = reviews;
    this.web = web;
  }

  @GetMapping
  public List<ApiViews.Plugin> list() {
    return reviews.registry().ids().stream().sorted(Comparator.naturalOrder())
        .map(id -> ApiViews.plugin(reviews.registry().find(id).orElseThrow(), web))
        .toList();
  }
}
