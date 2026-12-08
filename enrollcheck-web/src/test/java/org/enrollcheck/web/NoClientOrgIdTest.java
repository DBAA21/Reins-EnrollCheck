package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** TI-02: no endpoint takes an organization from the client: no parameter, path variable or body field. */
@SpringBootTest
class NoClientOrgIdTest {

  // The app's own controllers (Actuator adds a second mapping for its endpoints).
  @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping mappings;

  @Test
  void noHandlerTakesAnOrgId() {
    List<String> found = new ArrayList<>();
    mappings.getHandlerMethods().forEach((info, method) -> {
      for (var p : method.getMethodParameters()) {
        List<String> names = new ArrayList<>();
        var rp = p.getParameterAnnotation(RequestParam.class);
        if (rp != null) {
          names.add(rp.name().isEmpty() ? rp.value() : rp.name());
        }
        var pv = p.getParameterAnnotation(PathVariable.class);
        if (pv != null) {
          names.add(pv.name().isEmpty() ? pv.value() : pv.name());
        }
        var rh = p.getParameterAnnotation(RequestHeader.class);
        if (rh != null) {
          names.add(rh.name().isEmpty() ? rh.value() : rh.name());
        }
        if (p.hasParameterAnnotation(RequestBody.class) && p.getParameterType().isRecord()) {
          for (var c : p.getParameterType().getRecordComponents()) {
            names.add(c.getName());
          }
        }
        for (String n : names) {
          if (looksLikeOrgId(n)) {
            found.add(info + " -> " + n);
          }
        }
      }
    });
    assertThat(found).as("endpoints that accept an organization from the client").isEmpty();
    assertThat(mappings.getHandlerMethods()).as("the check saw the API").hasSizeGreaterThan(15);
  }

  /**
   * An organization id by name (owner decision, line S): "orgid" or "organizationid" once case and underscores are
   * ignored. Other organization fields, such as the Settings screen's organizationName, are not ids.
   */
  static boolean looksLikeOrgId(String name) {
    String n = name.toLowerCase(Locale.ROOT).replace("_", "");
    return n.contains("orgid") || n.contains("organizationid");
  }

  @Test
  void organizationNameIsNotAnOrgIdButEveryOrgIdSpellingIs() {
    assertThat(looksLikeOrgId("organizationName")).isFalse();
    assertThat(java.util.stream.Stream.of("orgId", "org_id", "ORGID", "organizationId", "organization_id",
        "OrganizationID", "targetOrgId")).allMatch(NoClientOrgIdTest::looksLikeOrgId);
    // The Settings screen's body really carries organizationName, and the main check passes with it.
    assertThat(java.util.Arrays.stream(SettingsController.Settings.class.getRecordComponents())
        .map(java.lang.reflect.RecordComponent::getName)).contains("organizationName");
  }
}
