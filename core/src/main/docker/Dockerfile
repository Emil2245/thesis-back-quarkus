# syntax=docker/dockerfile:1
# Imagen canónica del backend (multi-stage). Contexto de build = raíz del repo.
FROM docker.io/library/eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/ gradle/
COPY core/build.gradle.kts core/build.gradle.kts
COPY documentos/build.gradle.kts documentos/build.gradle.kts
COPY documentos-contract/build.gradle.kts documentos-contract/build.gradle.kts
RUN ./gradlew --no-daemon :core:dependencies > /dev/null || true
COPY core/src/ core/src/
COPY documentos-contract/src/ documentos-contract/src/
RUN ./gradlew --no-daemon :core:quarkusBuild -x :core:test -x :core:spotlessCheck

# UBI9 (x86-64-v2): UBI10 exige x86-64-v3 y el clúster de laboratorio no lo soporta (plan 031).
FROM registry.access.redhat.com/ubi9/openjdk-25-runtime:1.24
LABEL org.opencontainers.image.source="https://github.com/emil2245/thesis-back-quarkus" \
      org.opencontainers.image.title="propuestas-api"
USER root
RUN microdnf -y update ca-certificates && microdnf clean all
COPY --chown=185 --from=build /src/core/build/quarkus-app/lib/ /deployments/lib/
COPY --chown=185 --from=build /src/core/build/quarkus-app/*.jar /deployments/
COPY --chown=185 --from=build /src/core/build/quarkus-app/app/ /deployments/app/
COPY --chown=185 --from=build /src/core/build/quarkus-app/quarkus/ /deployments/quarkus/
EXPOSE 8080 9000
USER 185
# Heap al 50 % del límite del contenedor: con 75 % (576 MiB de 768) el heap más metaspace, código,
# hilos y memoria nativa superaban el límite y el kernel mataba el pod (OOMKilled) con 10
# exportaciones pesadas simultáneas (E5, 2026-12-18).
ENV QUARKUS_PROFILE=prod \
    JAVA_OPTS_APPEND="-XX:MaxRAMPercentage=50 -Djava.util.logging.manager=org.jboss.logmanager.LogManager" \
    JAVA_APP_JAR="/deployments/quarkus-run.jar"
ENTRYPOINT [ "/opt/jboss/container/java/run/run-java.sh" ]
