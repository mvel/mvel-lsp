plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "org.mvel"
version = "3.0.0-SNAPSHOT"

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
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
        local("/Applications/IntelliJ IDEA.app")
        bundledPlugin("org.jetbrains.plugins.textmate")
        plugin("com.redhat.devtools.lsp4ij", "0.9.0")
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("mvel3.test.serverJar",
        serverJar.asFile.absolutePath)
}

val serverJar = layout.projectDirectory.file("../mvel3-lsp-server/target/mvel3-lsp-server-jar-with-dependencies.jar")

tasks {
    prepareSandbox {
        doFirst {
            require(serverJar.asFile.exists()) {
                "Server JAR not found at ${serverJar.asFile.absolutePath}. " +
                    "Run './mvn clean install' in mvel-lsp first."
            }
        }
        from(serverJar) {
            into(pluginName.map { "$it/server" })
        }
        from(layout.projectDirectory.dir("src/main/resources/textmate")) {
            into(pluginName.map { "$it/textmate" })
        }
    }
}
