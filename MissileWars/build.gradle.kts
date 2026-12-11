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

plugins {
    steamwar.paper
    deploy
    steamwar.assayer
}

deploy {
    artifact(tasks.jar)
}

dependencies {
    compileOnly(libs.classindex)
    annotationProcessor(libs.classindex)
    compileOnly(project(":SpigotCore", "default"))
    compileOnly(project(":GameCore"))

    compileOnly(libs.fawe)

    assayerPlugin(project(":GameCore"))
    testCompileOnly(project(":GameCore"))
}

tasks.register<FightServer>("MissileWars21") {
    group = "run"
    description = "Run a 1.21 Dev MissileWars"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":KotlinCore:shadowJar")
    dependsOn(":GameCore:jar")
    dependsOn(":MissileWars:jar")
    template = "MissileWars"
    worldName = "Great_Wall"
    jar = "/jars/paper-26.3.jar"
}
