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

import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import java.util.concurrent.Callable

/*
 * Mixins (see de.steamwar.mixin.Mixin) live in mixinsrc/. They compile against the library jars and are then applied
 * to them (mixinJars), the main code compiles against the result and can use what the mixins add or make accessible.
 * At runtime the agent (Mixins.jar) applies the same mixins, it finds them through the index file in the
 * plugin jar. Types annotated with de.steamwar.mixin.ServerType go into the server class loader, the main code
 * compiles against them (build/mixed/server-types.jar).
 *
 * A project with this plugin builds on all projects with this plugin it depends on, also transitively (upstream):
 * - mixinJars applies their mixins together with its own, in the same order as the agent, so the main code sees what
 *   all of them change
 * - its mixins compile against the library jars with only the upstream mixins applied (upstreamMixinJars), and
 *   against the upstream server types
 * A project without mixins of its own can apply this plugin to compile against the upstream changes.
 */

plugins {
    java
    id("affected")
}

// The agent jar is only used through a task dependency
the<AffectedExtension>().withProject(":Mixins")
// Projects are configured alphabetically, its shadowJar task has to exist before it is referenced below
evaluationDependsOn(":Mixins")

val mixins = extensions.create<MixinExtension>("mixins")

val agentJar = rootProject.project(":Mixins").tasks.named("shadowJar")
val toolClasspath = agentJar.get().outputs.files

val sourceSets = the<SourceSetContainer>()
val mixin = sourceSets.create("mixin") {
    java.setSrcDirs(listOf("mixinsrc/"))
    resources.setSrcDirs(emptyList<String>())
}

val mixedDir = layout.buildDirectory.dir("mixed")
val upstreamMixedDir = layout.buildDirectory.dir("upstream-mixed")
val serverTypesJar = mixedDir.map { it.file("server-types.jar") }
val mixinIndexDir = layout.buildDirectory.dir("mixin-index")
fun Project.mixinIndexFile() = layout.buildDirectory.file("mixin-index/steamwar-mixins/${path.trim(':').replace(':', '_')}.list")
fun Project.mixinClasses() = the<SourceSetContainer>()["mixin"].java.destinationDirectory

project.dependencies {
    add(mixin.compileOnlyConfigurationName, project(":Mixins"))
    // Before the original libraries on the classpath, so javac sees the patched classes
    add("compileOnly", project.fileTree("build/mixed"))
    // The mixed jars carry de.steamwar.mixin.Patched markers
    add("compileOnly", project(":Mixins"))
}

/**
 * All projects with this plugin this one depends on, also transitively. Only call it once all projects are
 * configured (at execution, or from a Callable Gradle evaluates for the task graph).
 */
fun upstreamProjects(): List<Project> = configurations.getByName("compileClasspath").incoming.resolutionResult.allComponents
    .mapNotNull { (it.id as? ProjectComponentIdentifier)?.projectPath }
    .filter { it != project.path }
    .distinct().sorted()
    .map { rootProject.project(it) }
    .filter { it.plugins.hasPlugin("mixins") }

/** The Paper server jar of the paperweight dev bundle, a file dependency, or nothing without steamwar.paper */
fun paperServerJar(): List<File> = configurations.findByName(MixinExtension.PAPER_SERVER)?.files?.filter { it.name == "mappedServerJar.jar" } ?: emptyList()

/** The library jars of this project and of the upstream projects, from the compile classpath of this project */
fun libraryJars(): List<File> {
    val wanted = (listOf(project) + upstreamProjects()).flatMap { it.the<MixinExtension>().libraries.get() }.toSortedSet()
    val artifacts = configurations.getByName("compileClasspath").resolvedConfiguration.resolvedArtifacts
    return wanted.map { library ->
        if (library == MixinExtension.PAPER_SERVER) {
            return@map paperServerJar().singleOrNull()
                ?: throw GradleException("[mixins] ${project.path} builds on mixins for the Paper server, it needs the steamwar.paper plugin")
        }
        artifacts.firstOrNull { "${it.moduleVersion.id.group}:${it.moduleVersion.id.name}" == library }?.file
            ?: throw GradleException("[mixins] ${project.path} builds on mixins for $library, which is not on its compile classpath")
    }.distinct().sortedBy { it.name }
}

/** What MixinTool reads of the upstream projects: their mixin classes and indexes (built by their mixinJars) */
val upstreamInputs = files(Callable {
    upstreamProjects().flatMap { upstream ->
        listOf(upstream.the<SourceSetContainer>()["mixin"].output.classesDirs, upstream.tasks.named("mixinJars").map { upstream.layout.buildDirectory.dir("mixin-index").get() })
    }
})
// paperweight creates the Paper server jar in this task, the file dependency doesn't carry it
val paperweightSetup = tasks.matching { it.name == "paperweightUserdevSetup" }
val libraryInputs = files(Callable { libraryJars() }).builtBy(paperweightSetup)

fun upstreamArguments() = upstreamProjects().flatMap { upstream ->
    listOf("--upstream", upstream.mixinClasses().get().asFile.absolutePath, upstream.mixinIndexFile().get().asFile.absolutePath)
}

fun libraryArguments(outputDir: Directory) = libraryJars().flatMap {
    listOf(it.absolutePath, outputDir.file("${it.nameWithoutExtension}-mixed.jar").asFile.absolutePath)
}

val upstreamMixinJars = tasks.register<JavaExec>("upstreamMixinJars") {
    description = "Applies the mixins of the upstream projects to the library jars, the mixins of mixinsrc/ compile against the result."
    group = "mixins"

    inputs.files(upstreamInputs)
    inputs.files(libraryInputs)
    outputs.dir(upstreamMixedDir)

    classpath = toolClasspath
    mainClass.set("de.steamwar.MixinTool")
    dependsOn(agentJar)

    doFirst {
        upstreamMixedDir.get().asFile.deleteRecursively()
    }
    argumentProviders.add(CommandLineArgumentProvider { upstreamArguments() + libraryArguments(upstreamMixedDir.get()) })
}

// The server types of the upstream projects. Project dependencies resolve to jars or classes directories without the
// mixin classes, so they come from mixinJars directly. Server types share the server class loader, mixins and server
// types of this project can use them.
val upstreamServerTypes = files(Callable {
    upstreamProjects().map { upstream -> upstream.tasks.named("mixinJars").map { upstream.layout.buildDirectory.file("mixed/server-types.jar").get() } }
})

// First the upstream mixed jars, so javac sees the classes as the upstream mixins patched them
val upstreamMixed = files(Callable {
    if (upstreamProjects().isEmpty()) emptyList() else listOf(upstreamMixinJars.map { fileTree(upstreamMixedDir) })
})
// Libraries of the main code (Minecraft, Paper API, netty, ...). Project dependencies are plugins: mixin code runs in
// the server class loader and cannot see them, only the upstream server types.
mixin.compileClasspath = upstreamMixed + upstreamServerTypes + mixin.compileClasspath + files(configurations.named("compileClasspath").map { classpath ->
    classpath.incoming.artifactView { componentFilter { it is ModuleComponentIdentifier } }.files
}) + files(Callable { paperServerJar() }).builtBy(paperweightSetup)

tasks.named<JavaCompile>(mixin.compileJavaTaskName) {
    options.encoding = "UTF-8"
    // A mixin may not be newer than its target, the plugin libraries such as FAWE are still compiled for Java 21.
    // Not --release, the mixins export packages of java.base.
    sourceCompatibility = "21"
    targetCompatibility = "21"
}

val mixinJars = tasks.register<JavaExec>("mixinJars") {
    description = "Applies the mixins of mixinsrc/ and of the upstream projects to the library jars, the main code compiles against the result."
    group = "mixins"

    inputs.files(mixin.output.classesDirs)
    inputs.files(upstreamInputs)
    inputs.files(libraryInputs)
    outputs.dir(mixedDir)
    outputs.dir(mixinIndexDir)

    classpath = toolClasspath
    mainClass.set("de.steamwar.MixinTool")
    dependsOn(agentJar, mixin.classesTaskName)

    doFirst {
        if (mixins.libraries.get().isEmpty()) logger.warn("[mixins] No library jars configured for ${project.name}, mixins { fromCatalog(...) } is missing.")
        mixedDir.get().asFile.deleteRecursively()
    }
    argumentProviders.add(CommandLineArgumentProvider {
        // @ServerTypes go into their own jar, the main code compiles against it like against the mixed jars
        listOf("--mixins", mixin.java.destinationDirectory.get().asFile.absolutePath, mixinIndexFile().get().asFile.absolutePath, serverTypesJar.get().asFile.absolutePath) +
                upstreamArguments() + libraryArguments(mixedDir.get())
    })
}

tasks.named<JavaCompile>("compileJava") {
    dependsOn(mixinJars)
    // Not as a dependency: the compile classpath is resolved to find them
    classpath += upstreamServerTypes
}

// The plugin jar carries the compiled mixins and the index for the agent
sourceSets.named("main") {
    output.dir(mapOf("builtBy" to mixin.classesTaskName), mixin.java.destinationDirectory)
    output.dir(mapOf("builtBy" to mixinJars), mixinIndexDir)
}
