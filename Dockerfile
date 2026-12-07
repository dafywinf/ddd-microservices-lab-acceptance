# The spec runner image (T17): the specs, the DSL and their dependencies on a JRE, run by the JUnit console launcher.
# It runs the @Subsystem specs (pending ones excluded) against services that are already running, with the addresses
# from SitEnvironment's SUT_* variables, writes Allure results to /results, and exits non-zero if any spec fails.
#
#   docker build -t ddd-lab-acceptance .
#   docker run --rm -e SUT_ORDER_SERVICE_URL=... ddd-lab-acceptance        # extra arguments go to the launcher

FROM maven:3.10.2-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B -ntp dependency:go-offline
COPY src src
RUN mvn -q -B -ntp test-compile dependency:copy-dependencies -DincludeScope=test -DoutputDirectory=target/lib

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /src/target/lib lib
COPY --from=build /src/target/classes classes
COPY --from=build /src/target/test-classes test-classes
COPY docker/run-specs.sh run-specs.sh
RUN useradd --system --uid 10001 specs && mkdir /results && chown specs /results
USER specs
ENTRYPOINT ["/app/run-specs.sh"]
