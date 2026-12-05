package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.web.servlet.MockMvc;

/** DR-04: liveness and readiness answer without sign-in, show no details, and readiness follows the database. */
@SpringBootTest
@AutoConfigureMockMvc
@WithAnonymousUser
class HealthTest {

  @Autowired MockMvc mvc;

  @Test
  void livenessAndReadinessAreUpWithoutSignIn() throws Exception {
    String live = mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString();
    assertThat(live).contains("\"status\":\"UP\"");
    String ready = mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(ready).contains("\"status\":\"UP\"").doesNotContain("postgres").doesNotContain("details");
  }

  @Test
  void noOtherActuatorEndpointIsExposed() throws Exception {
    mvc.perform(get("/actuator/env")).andExpect(r -> assertThat(r.getResponse().getStatus()).isIn(404, 401, 403));
    mvc.perform(get("/actuator/beans")).andExpect(r -> assertThat(r.getResponse().getStatus()).isIn(404, 401, 403));
  }

  @Test
  void aDeadDatabaseMakesTheDependenciesDown() {
    var dead = new org.springframework.jdbc.datasource.AbstractDataSource() {
      @Override
      public java.sql.Connection getConnection() throws SQLException {
        throw new SQLException("connection refused", "08001");
      }

      @Override
      public java.sql.Connection getConnection(String u, String p) throws SQLException {
        return getConnection();
      }
    };
    assertThat(new DependencyHealth(dead, null).health().getStatus()).isEqualTo(Status.DOWN);
    assertThat(new DependencyHealth((javax.sql.DataSource) null, null).health().getStatus()).isEqualTo(Status.UP);
  }

  /** DR-04: when Neo4j is configured, readiness follows it too. */
  @Test
  void anUnreachableNeo4jMakesTheDependenciesDown() {
    org.neo4j.driver.Driver unreachable = (org.neo4j.driver.Driver) java.lang.reflect.Proxy.newProxyInstance(
        getClass().getClassLoader(), new Class<?>[] {org.neo4j.driver.Driver.class}, (proxy, method, args) -> {
          if (method.getName().equals("verifyConnectivity")) {
            throw new org.neo4j.driver.exceptions.ServiceUnavailableException("connection refused");
          }
          return null;
        });
    assertThat(new DependencyHealth((javax.sql.DataSource) null, unreachable).health().getStatus())
        .isEqualTo(Status.DOWN);
  }
}
