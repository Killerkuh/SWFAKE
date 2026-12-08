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
 * Paper server. The server gets the plugin of this project, SpigotCore, KotlinCore, FastAsyncWorldEdit and a SQLite
 * test database, and runs with the mixin agent like the production servers.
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

// Projects are configured alphabetically, the tasks of other projects have to exist before they are referenced
evaluationDependsOn(":Mixins")
evaluationDependsOn(":SpigotCore:SpigotCore_TestDatabase")
val mixinAgent = rootProject.project(":Mixins").tasks.named<AbstractArchiveTask>("shadowJar")
val testDatabase = rootProject.project(":SpigotCore:SpigotCore_TestDatabase").tasks.named<AbstractArchiveTask>("jar")

dependencies {
    worldEdit("maven.modrinth:fastasyncworldedit:2.16.3")
    // KotlinCore depends on SpigotCore, so SpigotCore takes its jar without a project dependency. The project dependencies
    // of all configurations decide which projects the CI rebuilds, and a cycle between them fails the build.
    if (project.path != ":SpigotCore") {
        add("assayerPlugin", project(":SpigotCore"))
        add("assayerPlugin", project(":KotlinCore"))
    }
    // The specs use SpigotCore, the server has it as plugin
    if (project.path != ":SpigotCore") add("testCompileOnly", project(":SpigotCore"))
}

configure<de.chaoscaot.assayer.gradle.AssayerExtension> {
    acceptEula = true // https://aka.ms/MinecraftEULA
    extraPlugins.from(worldEdit)
    // Simulates the MySQL database with SQLite
    extraPlugins.from(testDatabase)
    if (project.path == ":SpigotCore") {
        evaluationDependsOn(":KotlinCore")
        extraPlugins.from(rootProject.project(":KotlinCore").tasks.named<AbstractArchiveTask>("shadowJar"))
    }
    jvmArgs.addAll("-Xms1G", "-Xmx2G", "--add-opens", "java.base/jdk.internal.misc=ALL-UNNAMED", "-Dpaper.disablePluginRemapping=true")
    jvmArgs.add(mixinAgent.flatMap { it.archiveFile }.map { "-javaagent:${it.asFile.absolutePath}" })
    // Configs the plugin needs to enable: testserver/ is copied into the server directory, testworld/ into the world
    layout.projectDirectory.dir("testserver").let { if (it.asFile.isDirectory) serverFiles.from(it) }
    layout.projectDirectory.dir("testworld").let { if (it.asFile.isDirectory) worldTemplate.set(it) }
    // The server classes of the paperweight dev bundle come from the server itself
    configurations.findByName("mojangMappedServerRuntime")?.let { providedByPlugin.from(it) }
}

// Every spec starts a Paper server and takes minutes, so build and check (and the CI) leave them out. They are for
// developing a plugin and run only when asked for: ./gradlew :<project>:test
tasks.named("check") {
    // The java plugin adds the test suite named test, which runs the test task
    setDependsOn(dependsOn.filterNot { (it as? NamedDomainObjectProvider<*>)?.name == "test" })
}

val assayerServers = gradle.sharedServices.registerIfAbsent("assayerServers", AssayerServers::class) {
    maxParallelUsages = 2
}

tasks.named<Test>("test") {
    dependsOn(mixinAgent)
    usesService(assayerServers)
    // The failures of the specs carry the last lines of the server log, the CI only shows the console
    testLogging {
        events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Every project downloads Paper to the same file in the Gradle user home. Gradle rejects tasks that use the output of
// another project's download without depending on it, so only SpigotCore downloads it.
if (project.path != ":SpigotCore") {
    evaluationDependsOn(":SpigotCore")
    val download = rootProject.project(":SpigotCore").tasks.named<de.chaoscaot.assayer.gradle.DownloadPaper>("assayerDownloadPaper")
    tasks.named("assayerDownloadPaper") { enabled = false }
    tasks.named<de.chaoscaot.assayer.gradle.WriteHarnessConfig>("assayerConfig") { paperJar.set(download.flatMap { it.outputFile }) }
    tasks.named<Test>("test") { dependsOn(":SpigotCore:assayerPatchPaper") }
} else {
    // All servers share the libraries Paper downloads and patches on its first start, in the bundler directory of
    // Assayer. Servers starting at the same time read the half written files of each other, so the build fills it once.
    val config = tasks.named<de.chaoscaot.assayer.gradle.WriteHarnessConfig>("assayerConfig")
    val java25 = project.the<JavaToolchainService>().launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
    val patchPaper = tasks.register<JavaExec>("assayerPatchPaper") {
        group = "verification"
        description = "Downloads and patches the Paper server libraries the test servers share"
        classpath(tasks.named<de.chaoscaot.assayer.gradle.DownloadPaper>("assayerDownloadPaper").flatMap { it.outputFile })
        mainClass.set("io.papermc.paperclip.Main")
        javaLauncher.set(java25)
        systemProperty("paperclip.patchonly", "true")
        val bundlerRepoDir = config.flatMap { it.bundlerRepoDir }
        doFirst {
            File(bundlerRepoDir.get()).mkdirs()
            systemProperty("bundlerRepoDir", bundlerRepoDir.get())
        }
        workingDir = layout.buildDirectory.dir("assayer-patch").get().asFile.also { it.mkdirs() }
    }
    tasks.named<Test>("test") { dependsOn(patchPaper) }
}
