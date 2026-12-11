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
 * Plays replays of the ModularFightSystem: stored replays of fights and event fights live from the fight server.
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

    // The specs record a fight and play it back
    assayerPlugin(project(":GameCore"))
    assayerPlugin(project(":ModularFightSystem"))
    assayerPlugin(project(":ReplayRecorder"))
    testCompileOnly(project(":GameCore"))
    testCompileOnly(project(":ModularFightSystem"))
    testCompileOnly(project(":ReplayRecorder"))
}

assayer {
    // The ReplayRecorder stores the replays of the saved fights here instead of the storage of the production servers
    jvmArgs.add(layout.buildDirectory.dir("assayer/replays").map { "-DreplayStorage=${it.asFile.absolutePath}" })
}
