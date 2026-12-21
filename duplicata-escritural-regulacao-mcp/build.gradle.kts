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
    implementation("tools.jackson.core:jackson-databind")
    implementation("io.modelcontextprotocol.sdk:mcp-core:2.1.1")
    runtimeOnly("io.modelcontextprotocol.sdk:mcp-json-jackson3:2.1.1")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("regulacao.test.classpath", sourceSets.test.get().runtimeClasspath.asPath)
}
