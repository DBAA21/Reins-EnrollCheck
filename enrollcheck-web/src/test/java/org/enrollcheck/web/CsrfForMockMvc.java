package org.enrollcheck.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Test support: the autoconfigured MockMvc adds a valid CSRF token to every request, as the browser app does with
 * its X-XSRF-TOKEN header, so API tests exercise the API itself. CsrfTest builds its own MockMvc without this and
 * checks that a write without the token is refused.
 */
@Configuration
class CsrfForMockMvc {

  @Bean
  MockMvcBuilderCustomizer csrfOnEveryRequest() {
    return builder -> builder.defaultRequest(MockMvcRequestBuilders.get("/").with(csrf()));
  }
}
