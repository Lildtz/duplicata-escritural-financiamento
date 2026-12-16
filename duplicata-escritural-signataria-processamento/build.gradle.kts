import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    `java-library`
    `java-test-fixtures`
}

group = "br.com.duplicataescritural"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.withType<JavaCompile>().configureEach {
    // Preserva os nomes usados nas consultas parametrizadas do Spring Data.
    options.compilerArgs.add("-parameters")
}

repositories {
    mavenCentral()
}

dependencies {
    api(platform(SpringBootPlugin.BOM_COORDINATES))
    api("org.springframework.data:spring-data-jpa")

    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.springframework:spring-jdbc")
    implementation("org.hibernate.orm:hibernate-core")
    implementation("tools.jackson.core:jackson-databind")
    implementation("io.micrometer:micrometer-core")
    implementation("io.micrometer:micrometer-observation")
    implementation("org.slf4j:slf4j-api")
    compileOnly("org.springframework.boot:spring-boot-flyway")
    compileOnly("org.springframework.boot:spring-boot-health")
    compileOnly("org.flywaydb:flyway-core")

    testFixturesApi(platform(SpringBootPlugin.BOM_COORDINATES))
    testFixturesApi("org.testcontainers:testcontainers-postgresql")
    testFixturesImplementation("org.flywaydb:flyway-core")
    testFixturesRuntimeOnly("org.flywaydb:flyway-database-postgresql")
}
