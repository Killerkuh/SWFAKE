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
    jvmToolchain(25)
    sourceSets.named("test") {
        kotlin.srcDirs("testsrc/")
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
    acceptEula = true // https://aka.ms/MinecraftEULA
    extraPlugins.from(worldEdit)
    jvmArgs.addAll("-Xms1G", "-Xmx2G", "--add-opens", "java.base/jdk.internal.misc=ALL-UNNAMED", "-Dpaper.disablePluginRemapping=true")
    jvmArgs.add(mixinAgent.flatMap { it.archiveFile }.map { "-javaagent:${it.asFile.absolutePath}" })
    // The server classes of the paperweight dev bundle come from the server itself
    configurations.findByName("mojangMappedServerRuntime")?.let { providedByPlugin.from(it) }
}

tasks.named<Test>("test") {
    dependsOn(mixinAgent)
}
