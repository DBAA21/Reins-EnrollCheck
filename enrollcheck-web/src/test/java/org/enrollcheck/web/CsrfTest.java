package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * NFR-13: writes need the cookie-to-header CSRF token. The browser app reads the XSRF-TOKEN cookie and sends it back
 * as X-XSRF-TOKEN; a write without it is refused with a plain message. Signing in needs no token.
 */
@SpringBootTest
class CsrfTest {

  @Autowired WebApplicationContext context;

  /** Built by hand, without the test-wide CSRF token (CsrfForMockMvc). */
  MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private MockHttpSession signIn() throws Exception {
    var s = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(s).contentType("application/json")
        .content("{\"email\":\"dana@example.org\",\"password\":\"test-only-seed-password\"}"))
        .andExpect(status().isOk());
    return s;
  }

  @Test
  void aWriteWithoutTheTokenIsRefusedAndWithItGoesThrough() throws Exception {
    var s = signIn();
    // Any request hands the browser the token cookie.
    Cookie token = mvc.perform(get("/api/me").session(s)).andExpect(status().isOk()).andReturn().getResponse()
        .getCookie("XSRF-TOKEN");
    assertThat(token).as("XSRF-TOKEN cookie").isNotNull();
    assertThat(token.isHttpOnly()).as("the browser app must read it").isFalse();

    String path = "/api/packets/" + UUID.randomUUID() + "/reveals";
    String body = "{\"field\":\"f\",\"label\":\"l\"}";
    var refused = mvc.perform(post(path).session(s).contentType("application/json").content(body))
        .andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
    assertThat(refused).contains("This page is out of date. Reload it and try again.");
    mvc.perform(post(path).session(s).contentType("application/json").content(body).cookie(token)
            .header("X-XSRF-TOKEN", "wrong")).andExpect(status().isForbidden());

    // With the cookie echoed in the header the request reaches the API (no such packet: 404).
    mvc.perform(post(path).session(s).contentType("application/json").content(body).cookie(token)
        .header("X-XSRF-TOKEN", token.getValue())).andExpect(status().isNotFound());
  }

  /** What the browser app relies on: the sign-in answer already hands it a token for its first write. */
  @Test
  void theSignInAnswerCarriesTheTokenCookie() throws Exception {
    var r = mvc.perform(post("/api/auth/login").session(new MockHttpSession()).contentType("application/json")
        .content("{\"email\":\"dana@example.org\",\"password\":\"test-only-seed-password\"}"))
        .andExpect(status().isOk()).andReturn().getResponse();
    assertThat(r.getCookie("XSRF-TOKEN")).as("XSRF-TOKEN set by the sign-in answer").isNotNull();
  }

  @Test
  void signingInAndOutNeedNoToken() throws Exception {
    var s = signIn();
    mvc.perform(post("/api/auth/logout").session(s)).andExpect(status().is2xxSuccessful());
  }

  /** DR-08: no CSP outside prod unless configured; HSTS only on HTTPS requests. */
  @Test
  void hstsGoesOnlyWithHttps() throws Exception {
    assertThat(mvc.perform(get("/api/me")).andReturn().getResponse().getHeader("Strict-Transport-Security")).isNull();
    assertThat(mvc.perform(get("/api/me").secure(true)).andReturn().getResponse()
        .getHeader("Strict-Transport-Security")).contains("max-age=31536000").contains("includeSubDomains");
  }
}
