package org.enrollcheck.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/** The staff web app (SPEC section 4, D13): REST API on localhost, the review system inside. */
@SpringBootApplication
@EnableConfigurationProperties({WebSettings.class, Accounts.class})
public class EnrollCheckWebApp {

  public static void main(String[] args) {
    SpringApplication.run(EnrollCheckWebApp.class, args);
  }
}
