plugins {
    // Télécharge le JDK demandé par `jvmToolchain` quand la machine n'en a pas (cas d'un JRE seul).
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "agenteca-jetbrains"
