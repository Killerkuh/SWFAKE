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
 * The fight of two teams with schematics. Checks, replays and the recording are plugins of their own that configure
 * this one (CheckServer, ReplayPlayer, ReplayRecorder).
 */

plugins {
    steamwar.kotlin
    id("io.papermc.paperweight.userdev")
    alias(libs.plugins.shadow)
    deploy
    steamwar.assayer
}

deploy {
    artifact(tasks.shadowJar)
}

kotlin {
    jvmToolchain(25)
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

tasks.shadowJar {
    // Kotlin comes with KotlinCore, the rest with the plugins this one depends on
    dependencies {
        include(project(":HiderCore"))
    }
}

dependencies {
    paperweight.paperDevBundle(libs.versions.paper.get())
    compileOnly(project(":SpigotCore", "default"))
    compileOnly(project(":KotlinCore", "default"))
    compileOnly(project(":GameCore"))
    implementation(project(":HiderCore"))

    compileOnly(libs.fawe)

    assayerPlugin(project(":GameCore"))
    testCompileOnly(project(":GameCore"))
}

