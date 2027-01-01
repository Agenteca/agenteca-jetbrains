import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "io.github.agenteca"
version = "0.14.0"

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

// ahub in one file, taken from the published @agenteca/cli package (version and integrity pinned in
// gradle.properties): the plugin runs it with the Node.js of the machine, so its users install
// nothing from npm. For development, -PahubBundle=<path to bundle/ahub.cjs> takes a local build.
abstract class IncludedAhub : DefaultTask() {
    @get:Input abstract val cliVersion: Property<String>
    @get:Input abstract val integrity: Property<String>
    @get:Optional @get:InputFile abstract val localBundle: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val files: FileSystemOperations

    @TaskAction
    fun include() {
        val out = outputDir.get().asFile.resolve("ahub")
        files.delete { delete(out) }
        out.mkdirs()
        if (localBundle.isPresent) {
            val bundle = localBundle.get().asFile
            bundle.copyTo(out.resolve("ahub.cjs"), overwrite = true)
            File("${bundle.path}.LEGAL.txt").takeIf { it.exists() }?.copyTo(out.resolve("ahub.cjs.LEGAL.txt"), overwrite = true)
            return
        }
        val version = cliVersion.get()
        val bytes = URI("https://registry.npmjs.org/@agenteca/cli/-/cli-$version.tgz").toURL().openStream().use { it.readBytes() }
        val digest = "sha512-" + Base64.getEncoder()
            .encodeToString(MessageDigest.getInstance("SHA-512").digest(bytes))
        check(digest == integrity.get()) { "@agenteca/cli $version: integrity $digest, expected ${integrity.get()} (gradle.properties)" }
        val tgz = temporaryDir.resolve("cli.tgz").apply { writeBytes(bytes) }
        files.copy {
            from(archives.tarTree(archives.gzip(tgz))) { include("package/bundle/ahub.cjs", "package/bundle/ahub.cjs.LEGAL.txt") }
            eachFile { path = name }
            includeEmptyDirs = false
            into(out)
        }
        check(out.resolve("ahub.cjs").exists()) { "@agenteca/cli $version has no bundle/ahub.cjs" }
    }
}

val includedAhub = tasks.register<IncludedAhub>("includedAhub") {
    cliVersion.set(providers.gradleProperty("ahubVersion"))
    integrity.set(providers.gradleProperty("ahubIntegrity"))
    localBundle.set(providers.gradleProperty("ahubBundle").map { layout.projectDirectory.file(it) })
    outputDir.set(layout.buildDirectory.dir("generated/ahub"))
}
sourceSets.main { resources.srcDir(includedAhub) }
