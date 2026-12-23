import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    application
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

application {
    mainClass = "br.com.duplicataescritural.regulacao.ConsultaRegulatoria"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("io.opentelemetry:opentelemetry-sdk-trace")
    implementation("tools.jackson.core:jackson-databind")
    implementation("io.modelcontextprotocol.sdk:mcp-core:2.1.1")
    runtimeOnly("io.modelcontextprotocol.sdk:mcp-json-jackson3:2.1.1")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    val ollama = providers.environmentVariable("TESTE_OLLAMA_LOCAL").orElse("")
    val embeddings = providers.environmentVariable("TESTE_EMBEDDING_LOCAL").orElse("")
    inputs.property("testeOllamaLocal", ollama)
    inputs.property("testeEmbeddingLocal", embeddings)
    useJUnitPlatform {
        if (ollama.get() != "1" || providers.environmentVariable("CI").orNull.equals("true", ignoreCase = true)
            || providers.environmentVariable("GITHUB_ACTIONS").orNull == "true") {
            excludeTags("modelo-real")
        }
    }
    systemProperty("regulacao.test.classpath", sourceSets.test.get().runtimeClasspath.asPath)
}
