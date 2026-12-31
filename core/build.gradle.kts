plugins {
    java
    alias(libs.plugins.quarkus)
    alias(libs.plugins.spotless)
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    implementation(project(":documentos-contract"))
    implementation(enforcedPlatform(libs.quarkus.platform.bom))
    implementation(platform(libs.quarkus.amazon.services.bom))

    implementation(libs.quarkus.amazon.s3)
    implementation(libs.aws.sdk.url.connection.client)
    implementation(libs.quarkus.hibernate.orm.panache)
    implementation(libs.quarkus.rest)
    implementation(libs.quarkus.rest.jackson)
    implementation(libs.quarkus.smallrye.health)
    implementation(libs.quarkus.micrometer.registry.prometheus)
    implementation(libs.quarkus.logging.json)
    implementation(libs.quarkus.smallrye.jwt.build)
    implementation(libs.quarkus.hibernate.validator)
    implementation(libs.quarkus.smallrye.jwt)
    implementation(libs.quarkus.security.jpa)
    implementation(libs.quarkus.flyway)
    implementation(libs.quarkus.smallrye.openapi)
    implementation(libs.quarkus.jdbc.postgresql)
    implementation(libs.quarkus.config.yaml)
    implementation(libs.quarkus.arc)
    implementation(libs.quarkus.mailer)
    implementation(libs.quarkus.elytron.security.common)

    implementation(libs.commons.csv)
    implementation(libs.jackson.databind.nullable)

    testImplementation(libs.quarkus.junit5)
    testImplementation(libs.quarkus.junit5.mockito)
    testImplementation(libs.rest.assured)
    testImplementation(libs.jackson.databind)
    testImplementation(libs.jqwik)
}

// CVE-2026-75595: Quarkus 3.40.x pins netty-handler 4.1.138.
// Keep the latest 4.1.x patch until the BOM incorporates it.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "io.netty" && requested.version?.startsWith("4.1.") == true) {
            useVersion("4.1.139.Final")
            because("CVE-2026-75595")
        }
        // Quarkus 3.40.x fija brotli4j 1.23.0. Incluye las bibliotecas nativas.
        if (requested.group == "com.aayushatharva.brotli4j") {
            useVersion("1.24.0")
            because("CVE-2026-111497")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
    options.compilerArgs.add("-Xlint:all")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Legacy integration fixtures live at repository-root api/bruno and plans/.
    workingDir = rootProject.projectDir
    // Sin esto, cambiar solo una semilla o su script no volvería a ejecutar las pruebas.
    inputs.dir(rootProject.file("semillas"))
    inputs.dir(rootProject.file("scripts"))
    maxHeapSize = "3g"
    include("**/*Test.class")
    include("**/*IT.class")
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
    if (project.findProperty("mspdi.official.xsd") != null) {
        systemProperty("mspdi.official.xsd", project.findProperty("mspdi.official.xsd"))
    }
}

spotless {
    java {
        palantirJavaFormat()
    }
}

tasks.named("check") {
    dependsOn("spotlessCheck")
}
