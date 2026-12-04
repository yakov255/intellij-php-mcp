import org.jetbrains.changelog.Changelog
import org.jetbrains.changelog.markdownToHTML
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.intellij.platform")
    id("org.jetbrains.changelog")
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.8.0")

    val kotlinxSerializationJsonVersion = "1.11.0"
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:$kotlinxSerializationJsonVersion")

    intellijPlatform {
        create(
            providers.gradleProperty("platformType"),
            providers.gradleProperty("platformVersion"),
        )

        bundledPlugins(providers.gradleProperty("platformBundledPlugins").map { it.split(',') })
        plugins(providers.gradleProperty("platformPlugins").map { it.split(',') })

        testFramework(TestFrameworkType.Platform)
    }
}

intellijPlatform {
    pluginConfiguration {
        name = providers.gradleProperty("pluginName")
        version = providers.gradleProperty("pluginVersion")

        description = providers.fileContents(layout.projectDirectory.file("README.md")).asText.map {
            val start = "<!-- Plugin description -->"
            val end = "<!-- Plugin description end -->"
            with(it.lines()) {
                if (!containsAll(listOf(start, end))) {
                    throw GradleException("Plugin description section not found in README.md:\n$start ... $end")
                }
                subList(indexOf(start) + 1, indexOf(end)).joinToString("\n").let(::markdownToHTML)
            }
        }

        val changelog = project.changelog
        changeNotes = providers.gradleProperty("pluginVersion").map { pluginVersion ->
            with(changelog) {
                renderItem(
                    (getOrNull(pluginVersion) ?: getUnreleased())
                        .withHeader(false)
                        .withEmptySections(false),
                    Changelog.OutputType.HTML,
                )
            }
        }

        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = providers.gradleProperty("pluginUntilBuild")
        }
    }

    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
        channels = providers.gradleProperty("pluginVersion").map { listOf(it.substringAfter('-', "").substringBefore('.').ifEmpty { "default" }) }
    }

    pluginVerification {
        ides {
            recommended()
        }
        failureLevel = (VerifyPluginTask.FailureLevel.ALL
            - VerifyPluginTask.FailureLevel.COMPATIBILITY_PROBLEMS
            - VerifyPluginTask.FailureLevel.INTERNAL_API_USAGES
            - VerifyPluginTask.FailureLevel.DEPRECATED_API_USAGES
            - VerifyPluginTask.FailureLevel.EXPERIMENTAL_API_USAGES).toList()
    }
}

changelog {
    groups.empty()
    repositoryUrl = providers.gradleProperty("pluginRepositoryUrl")
    versionPrefix = ""
}

tasks {
    wrapper {
        gradleVersion = providers.gradleProperty("gradleVersion").get()
    }

    publishPlugin {
        dependsOn(patchChangelog)
    }

    val pluginId = providers.gradleProperty("pluginGroup")
    val pluginName = providers.gradleProperty("pluginName")
    val sinceBuild = providers.gradleProperty("pluginSinceBuild")
    val untilBuild = providers.gradleProperty("pluginUntilBuild")
    val repo = "https://github.com/yakov255/intellij-php-mcp"

    register("generateUpdatePluginsXml") {
        group = "distribution"
        description = "Generates docs/updatePlugins.xml from CHANGELOG.md for GitHub Pages"

        val docsDir = layout.projectDirectory.dir("docs")
        val changelogFile = layout.projectDirectory.file("CHANGELOG.md")

        inputs.file(changelogFile)
        outputs.dir(docsDir)

        doLast {
            val text = changelogFile.asFile.readText()
            val sections = text.split(Regex("(?m)^## "))

            val xml = buildString {
                appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                appendLine("<plugins>")
                for (section in sections) {
                    val headerMatch = Regex("""\[(\d[\w.-]*)\]""").find(section)
                    if (headerMatch == null) continue
                    val ver = headerMatch.groupValues[1].trim()
                    val bodyLines = section.lines().drop(1).dropWhile { it.isBlank() }
                    val rawNotes = bodyLines.joinToString("\n").trim()
                    val htmlNotes = if (rawNotes.isNotBlank()) markdownToHTML(rawNotes) else ""

                    appendLine("""    <plugin id="${pluginId.get()}" url="$repo/releases/download/$ver/intellij-php-mcp-$ver.zip" version="$ver">""")
                    appendLine("        <name>${pluginName.get()}</name>")
                    appendLine("        <vendor>yakov255</vendor>")
                    appendLine("""        <idea-version since-build="${sinceBuild.get()}" until-build="${untilBuild.get()}"/>""")
                    if (htmlNotes.isNotBlank()) {
                        appendLine("        <change-notes><![CDATA[$htmlNotes]]></change-notes>")
                    }
                    appendLine("    </plugin>")
                }
                appendLine("</plugins>")
            }

            docsDir.asFile.mkdirs()
            docsDir.file("updatePlugins.xml").asFile.writeText(xml)
            logger.lifecycle("Generated docs/updatePlugins.xml with ${sections.count { Regex("""\[(\d[\w.-]*)\]""").containsMatchIn(it) }} version(s)")
        }
    }
}
