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
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.ai:mcp-spring-webmvc:2.0.4")
    implementation("io.modelcontextprotocol.sdk:mcp-json-jackson3:2.1.1")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    runtimeOnly("org.postgresql:postgresql")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(project(":duplicata-escritural-agente-financiamento"))
    testImplementation("io.micrometer:micrometer-registry-prometheus")
    // Decodifica somente os spans recebidos pela fixture OTLP efêmera do teste vertical.
    testImplementation("io.opentelemetry.proto:opentelemetry-proto:1.9.0-alpha")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
}

val emCi = providers.environmentVariable("CI").orElse("").map { it.equals("true", ignoreCase = true) }
val noGitHubActions = providers.environmentVariable("GITHUB_ACTIONS").orElse("").map { it == "true" }
val testeOllamaLocal = providers.environmentVariable("TESTE_OLLAMA_LOCAL").orElse("")
val testeOpenAi = providers.environmentVariable("TESTE_OPENAI").orElse("")
    .map { it in setOf("completo", "abstencao", "orquestracao", "orquestracao-terra", "orquestracao-terra-complemento") }

tasks.withType<Test> {
    useJUnitPlatform {
        if (emCi.get() || noGitHubActions.get() || (testeOllamaLocal.get() != "1" && !testeOpenAi.get())) {
            excludeTags("modelo-real")
        }
    }
    // Os JARs são entradas da fixture de processos, fora do classpath do Banco DUP.
    for (papel in listOf("api", "worker")) {
        val subprojeto = ":duplicata-escritural-signataria-$papel"
        val propriedade = "signataria.$papel.jar"
        dependsOn("$subprojeto:bootJar")
        val jar = providers.provider {
            project(subprojeto).tasks.named<Jar>("bootJar").get().archiveFile.get().asFile
        }
        inputs.file(jar).withPropertyName(propriedade).withPathSensitivity(PathSensitivity.NONE)
        doFirst {
            systemProperty(propriedade, jar.get().absolutePath)
        }
    }
}
