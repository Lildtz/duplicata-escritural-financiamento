plugins {
    `java-library`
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
    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("io.opentelemetry:opentelemetry-sdk-trace")
    api("org.springframework.ai:spring-ai-model:2.0.4")
    implementation("org.springframework.ai:spring-ai-ollama:2.0.4")
    implementation("org.springframework.ai:spring-ai-openai:2.0.4")
    implementation("com.openai:openai-java-client-okhttp:4.101.0")
    implementation("io.modelcontextprotocol.sdk:mcp-core:2.1.1")
    implementation("io.modelcontextprotocol.sdk:mcp-json-jackson3:2.1.1")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    dependsOn(":duplicata-escritural-regulacao-mcp:installDist")
    systemProperty("regulacao.distribuicao", rootProject.layout.projectDirectory.dir(
        "duplicata-escritural-regulacao-mcp/build/install/duplicata-escritural-regulacao-mcp").asFile)
}
