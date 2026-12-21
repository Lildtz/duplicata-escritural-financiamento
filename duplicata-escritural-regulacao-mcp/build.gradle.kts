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
    testImplementation(platform(SpringBootPlugin.BOM_COORDINATES))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
