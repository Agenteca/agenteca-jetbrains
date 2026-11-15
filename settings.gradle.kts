plugins {
    // Downloads the JDK requested by `jvmToolchain` when the machine has none (only a JRE).
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "agenteca-jetbrains"
