plugins {
    java
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

group = "br.com.duplicataescritural"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":duplicata-escritural-signataria-processamento"))
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.kafka:spring-kafka")

    constraints {
        runtimeOnly("at.yawk.lz4:lz4-java:1.11.4") {
            because("corrige CVE-2026-106451 enquanto o Spring Boot 4.1.x gerencia kafka-clients 4.2.2")
        }
        runtimeOnly("org.xerial.snappy:snappy-java:1.1.10.9") {
            because("corrige CVE-2026-108106 e CVE-2026-93451 enquanto o Spring Boot 4.1.x gerencia kafka-clients 4.2.2")
        }
    }

    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    runtimeOnly("org.postgresql:postgresql")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")

    testImplementation(testFixtures(project(":duplicata-escritural-signataria-processamento")))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-kafka")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
