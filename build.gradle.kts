import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    id("org.springframework.boot") version "4.1.2" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
}

subprojects {
    plugins.withId("org.springframework.boot") {
        val bootJar = tasks.named<BootJar>("bootJar")
        tasks.register<Sync>("prepararBootJarCi") {
            from(bootJar.flatMap { it.archiveFile })
            into(layout.buildDirectory.dir("bootjar-ci"))
            rename { "app.jar" }
        }
    }
}
