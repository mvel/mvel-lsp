plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "org.mvel"
version = "3.0.0-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
        marketplace()
    }
}

dependencies {
    intellijPlatform {
        intellijIdeaCommunity("2024.1")
        bundledPlugin("org.jetbrains.plugins.textmate")
        plugin("com.redhat.devtools.lsp4ij", "0.11.0")
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks {
    prepareSandbox {
        from(layout.projectDirectory.file("../mvel3-lsp-server/target/mvel3-lsp-server-jar-with-dependencies.jar")) {
            into(pluginName.map { "$it/server" })
        }
    }
}
