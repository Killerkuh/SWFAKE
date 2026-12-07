/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

/*
 * Plugin tests with Assayer (https://github.com/Chaoscaot/Assayer): the Kotlin specs in testsrc/ run inside a real
 * Paper server. The server gets the plugin of this project, SpigotCore, KotlinCore and FastAsyncWorldEdit, and runs
 * with the mixin agent like the production servers.
 */

// The specs are Kotlin. Java plugins get no Kotlin standard library in their jar, KotlinCore provides it on the server.
if (!pluginManager.hasPlugin("org.jetbrains.kotlin.jvm")) {
    extra["kotlin.stdlib.default.dependency"] = "false"
    apply(plugin = "org.jetbrains.kotlin.jvm")
    dependencies.add("testImplementation", "org.jetbrains.kotlin:kotlin-stdlib")
}
apply(plugin = "de.chaoscaot.assayer")

configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
    jvmToolchain(21)
    sourceSets.named("test") {
        kotlin.srcDirs("testsrc/")
    }
}

// The Assayer harness is built with Kotlin 2.4. The server has the Kotlin of KotlinCore, the specs use that one instead
// of loading a second one.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileTestKotlin") {
    compilerOptions.freeCompilerArgs.add("-Xskip-metadata-version-check")
}
val kotlinVersion = org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion(logger)
val coroutines = the<VersionCatalogsExtension>().named("libs").findLibrary("coroutinesCore").get()
val coroutinesVersion = coroutines.get().versionConstraint.requiredVersion
val kotlinCore: Configuration = configurations.create("assayerKotlinCore")
dependencies {
    kotlinCore("org.jetbrains.kotlin:kotlin-stdlib:$kotlinVersion")
    kotlinCore(coroutines)
}
configurations.matching { it.name.startsWith("test") }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-stdlib")) useVersion(kotlinVersion)
        if (requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-coroutines")) useVersion(coroutinesVersion)
    }
}

val worldEdit: Configuration = configurations.create("assayerWorldEdit") {
    isTransitive = false
}

val mixinAgent = rootProject.project(":Mixins").tasks.named<AbstractArchiveTask>("shadowJar")

dependencies {
    worldEdit("maven.modrinth:fastasyncworldedit:2.16.3")
    for (core in listOf(":SpigotCore", ":KotlinCore")) {
        if (project.path != core) add("assayerPlugin", project(core))
    }
    // TestDatabase and the other helpers
    if (project.path != ":SpigotCore") add("testImplementation", testFixtures(project(":SpigotCore")))
}

configure<de.chaoscaot.assayer.gradle.AssayerExtension> {
    paperVersion = "1.21.6"
    acceptEula = true // https://aka.ms/MinecraftEULA
    // Assayer only picks the shadow jar of the com.gradleup.shadow plugin
    pluginManager.withPlugin("com.github.johnrengelman.shadow") {
        pluginJar.set(tasks.named<AbstractArchiveTask>("shadowJar").flatMap { it.archiveFile })
    }
    extraPlugins.from(worldEdit)
    providedByPlugin.from(kotlinCore)
    jvmArgs.addAll("-Xms1G", "-Xmx2G", "--add-opens", "java.base/jdk.internal.misc=ALL-UNNAMED", "-Dpaper.disablePluginRemapping=true")
    jvmArgs.add(mixinAgent.flatMap { it.archiveFile }.map { "-javaagent:${it.asFile.absolutePath}" })
}

tasks.named<Test>("test") {
    dependsOn(mixinAgent)
}
