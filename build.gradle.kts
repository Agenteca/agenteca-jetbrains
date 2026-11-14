import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "dev.agenteca"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        intellijIdea("2025.3")
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // Niveau de langage de la bibliothèque Kotlin fournie par la plateforme 2025.3.
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
        languageVersion.set(KotlinVersion.KOTLIN_2_2)
        // Pas de méthodes-ponts pour les interfaces Kotlin de la plateforme : sinon le plugin
        // « redéfinit » malgré lui des méthodes dépréciées ou expérimentales de ToolWindowFactory.
        freeCompilerArgs.add("-jvm-default=no-compatibility")
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "253"
            untilBuild = provider { null }
        }
    }
    publishing {
        // Marketplace token, read from the environment by the release workflow. Never commit it.
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
    pluginVerification {
        ides {
            // Par défaut, l'IDE de compilation, déjà téléchargé. Avec -PverifyRecommended : toutes les
            // versions recommandées par JetBrains (des dizaines de gigaoctets, à réserver à la CI).
            if (providers.gradleProperty("verifyRecommended").isPresent) recommended() else current()
        }
    }
}
