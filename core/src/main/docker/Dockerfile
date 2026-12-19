# syntax=docker/dockerfile:1
# Imagen canónica del backend (multi-stage). Contexto de build = raíz del repo.
# Bases fijadas por digest; para actualizarlas se cambia la etiqueta y el digest.
FROM docker.io/library/eclipse-temurin:25.0.5.1_2-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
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
FROM registry.access.redhat.com/ubi9/openjdk-25-runtime:1.24-6@sha256:b753ec2199c2871282009c1c48dfe11f750c2ac1cfe6acb7c98cd7c75d8c5de7
LABEL org.opencontainers.image.source="https://github.com/emil2245/thesis-back-quarkus" \
      org.opencontainers.image.title="propuestas-api"
USER root
# Correcciones de UBI posteriores a la base (glibc, OpenSSL, Python...). shadow-utils sobra en
# ejecución; Python no se puede quitar: lo exigen crypto-policies, NSS y el JDK.
RUN microdnf -y update && microdnf -y remove shadow-utils && microdnf clean all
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
