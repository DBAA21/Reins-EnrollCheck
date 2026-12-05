package org.enrollcheck.web;

import java.io.IOException;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the built frontend (classpath {@code static/}, packed by the Maven "frontend" profile). Its routes are the
 * browser's ({@code /packets/p-1}, {@code /approvals}, ...), so a GET that matches no file and isn't under
 * {@code /api} gets index.html. A missing file with an extension ({@code .js}, {@code .png}) stays a 404, and so does
 * an unknown {@code /api} or {@code /actuator} path.
 */
@Configuration
public class FrontendRoutes implements WebMvcConfigurer {

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry.addResourceHandler("/**")
        .addResourceLocations("classpath:/static/")
        .resourceChain(true)
        .addResolver(new PathResourceResolver() {
          @Override
          protected Resource getResource(String path, Resource location) throws IOException {
            Resource requested = location.createRelative(path);
            if (requested.exists() && requested.isReadable()) {
              return requested;
            }
            // An unknown API or actuator path (only health is exposed, DR-04) stays a 404, never the page.
            if (path.startsWith("api/") || path.equals("api") || path.startsWith("actuator")
                || lastSegment(path).contains(".")) {
              return null;
            }
            Resource index = location.createRelative("index.html");
            return index.exists() && index.isReadable() ? index : null;
          }
        });
  }

  private static String lastSegment(String path) {
    return path.substring(path.lastIndexOf('/') + 1);
  }
}
