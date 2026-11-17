import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "io.github.agenteca"
version = "0.2.0"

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
        // Language level of the Kotlin library provided by the 2025.3 platform.
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
        languageVersion.set(KotlinVersion.KOTLIN_2_2)
        // No bridge methods for the platform's Kotlin interfaces: otherwise the plugin would
        // unintentionally "override" deprecated or experimental methods of ToolWindowFactory.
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
    signing {
        // Author signature, so that IDEs do not warn at installation. The certificate chain, the
        // private key and its password come from the environment (GitHub secrets in the release
        // workflow, a local shell for the first upload). Never commit them.
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }
    publishing {
        // Marketplace token, read from the environment by the release workflow. Never commit it.
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
    pluginVerification {
        ides {
            // By default, the build IDE, already downloaded. With -PverifyRecommended: every version
            // recommended by JetBrains (tens of gigabytes, best kept for CI).
            if (providers.gradleProperty("verifyRecommended").isPresent) recommended() else current()
        }
    }
}
