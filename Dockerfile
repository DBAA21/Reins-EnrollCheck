# DR-05: the EnrollCheck web app (API plus the built frontend) as one image.
#   docker build -t enrollcheck-web:$(git rev-parse HEAD) .
# Stage 1 builds the jar with Maven (the frontend profile downloads its own Node and builds frontend/); stage 2 runs
# it on a JRE as a non-root user. No secret is used at build time; every setting comes from the environment at run
# time (DR-01).

FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -DskipTests package -pl enrollcheck-web -am \
 && cp enrollcheck-web/target/enrollcheck-web.jar /app.jar

FROM eclipse-temurin:21-jre-jammy
RUN groupadd --system --gid 10001 enrollcheck \
 && useradd --system --uid 10001 --gid enrollcheck --home-dir /var/lib/enrollcheck --shell /usr/sbin/nologin enrollcheck \
 && mkdir -p /var/lib/enrollcheck/data \
 && chown -R enrollcheck:enrollcheck /var/lib/enrollcheck
COPY --from=build /app.jar /opt/enrollcheck/enrollcheck-web.jar

# Safe defaults; the operator overrides any of them. Prod refuses to start until its required variables are set.
ENV SPRING_PROFILES_ACTIVE=prod \
    SERVER_ADDRESS=0.0.0.0 \
    SERVER_PORT=8080 \
    ENROLLCHECK_DATA_DIR=/var/lib/enrollcheck/data \
    TZ=UTC \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Duser.timezone=UTC"

USER enrollcheck:enrollcheck
WORKDIR /var/lib/enrollcheck
EXPOSE 8080
VOLUME ["/var/lib/enrollcheck/data"]

# Liveness only: the process answers. Readiness (/actuator/health/readiness) is for the load balancer.
# Plain bash, so the runtime image needs no curl.
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=5 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/${SERVER_PORT} \
    && printf "GET /actuator/health/liveness HTTP/1.0\r\nHost: localhost\r\n\r\n" >&3 \
    && head -n1 <&3 | grep -q " 200 "'

# exec form: the JVM is PID 1 and gets SIGTERM directly (graceful shutdown, DR-06).
ENTRYPOINT ["java", "-jar", "/opt/enrollcheck/enrollcheck-web.jar"]
