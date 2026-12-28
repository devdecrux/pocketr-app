import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    id("org.springframework.boot") version "4.1.1"
    id("io.spring.dependency-management") version "1.1.7"
    kotlin("plugin.jpa") version "2.4.21"
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
    kotlin("plugin.lombok") version "2.4.21"
    jacoco
}

group = "com.decrux"
version = "0.0.1-SNAPSHOT"
description = "Spring Boot backend for Pocketr, implementing a stateful budgeting API with double-entry accounting"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

configurations {
    compileOnly {
        extendsFrom(configurations.annotationProcessor.get())
    }
}

repositories {
    mavenCentral()
}

dependencyLocking {
    lockAllConfigurations()
}

// Security patches ahead of the Spring Boot BOM (SonarCloud SCA).
// TODO: Remove these overrides once Spring Boot ships these versions.
extra["jackson-bom.version"] = "3.1.8"
extra["tomcat.version"] = "11.0.27"
extra["postgresql.version"] = "42.7.14"

// CVE-2026-104721 is fixed only in Logback 1.6.x, while Spring Boot 4.1 still manages the 1.5.x line.
// TODO: Remove this override once Spring Boot manages Logback 1.6.5 or newer.
extra["logback.version"] = "1.6.5"

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-security")
    // JWT signing for the Enable Banking API (NimbusJwtEncoder). Not the resource-server starter: login is unchanged.
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("tools.jackson.module:jackson-module-kotlin")
    compileOnly("org.projectlombok:lombok")
    developmentOnly("org.springframework.boot:spring-boot-devtools")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    annotationProcessor("org.projectlombok:lombok")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation(kotlin("test"))
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(25)

    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

ktlint {
    version.set("1.8.0")
    outputToConsole.set(true)
    ignoreFailures.set(false)
    additionalEditorconfig.set(
        mapOf(
            "ktlint_standard_package-name" to "disabled",
            "ij_kotlin_packages_to_use_import_on_demand" to "",
        ),
    )
    reporters {
        reporter(org.jlleitschuh.gradle.ktlint.reporter.ReporterType.HTML)
        reporter(org.jlleitschuh.gradle.ktlint.reporter.ReporterType.CHECKSTYLE)
    }
    filter {
        exclude("**/generated/**")
    }
}

// ktlint 1.8.0 breaks on the Kotlin 2.4 compiler ("Extensions storage is not registered"), so its own classpath stays on 2.3.x.
// TODO: Remove this block once a ktlint release supports Kotlin 2.4, and bump `ktlint { version }` to it.
configurations.matching { it.name.startsWith("ktlint") }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin") {
            useVersion("2.3.21")
        }
    }
}

tasks.named("check") {
    dependsOn("ktlintCheck")
}

tasks.register("lint") {
    group = "verification"
    description = "Runs Kotlin lint checks."
    dependsOn("ktlintCheck")
}

tasks.register("lintFix") {
    group = "formatting"
    description = "Auto-formats Kotlin sources with ktlint."
    dependsOn("ktlintFormat")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.test {
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required = true
        html.required = false
    }
}
