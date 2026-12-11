/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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
 * Runs the ModularFightSystem as check server: a checker reviews a schematic that waits for its check.
 */

plugins {
    steamwar.kotlin
    id("io.papermc.paperweight.userdev")
    deploy
    steamwar.assayer
}

deploy {
    artifact(tasks.jar)
}

kotlin {
    jvmToolchain(25)
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

dependencies {
    paperweight.paperDevBundle(libs.versions.paper.get())
    compileOnly(project(":SpigotCore", "default"))
    compileOnly(project(":KotlinCore", "default"))
    compileOnly(project(":GameCore"))
    compileOnly(project(":ModularFightSystem"))
    compileOnly(project(":HiderCore"))
    compileOnly(libs.fawe)

    assayerPlugin(project(":GameCore"))
    assayerPlugin(project(":ModularFightSystem"))
    testCompileOnly(project(":GameCore"))
    testCompileOnly(project(":ModularFightSystem"))
}

// The check server stops if the schematic to check does not exist. The test database is new on every start, a test-only
// plugin puts the schematic into it before the ModularFightSystem starts the fight.
val testSchematic: SourceSet by sourceSets.creating {
    kotlin.srcDirs("testschematic/")
    resources {
        srcDirs("testschematic/")
        exclude("**/*.kt")
    }
}

dependencies {
    "testSchematicCompileOnly"(libs.paperapi)
    "testSchematicCompileOnly"(project(":SpigotCore", "default"))
    "testSchematicCompileOnly"(libs.fawe)
}

val testSchematicJar = tasks.register<Jar>("testSchematicJar") {
    archiveBaseName.set("CheckServerTestSchematic")
    from(testSchematic.output)
}

assayer {
    extraPlugins.from(testSchematicJar)
    // The first schematic of the test database, created by the test-only plugin
    jvmArgs.add("-DcheckSchemID=1")
}
