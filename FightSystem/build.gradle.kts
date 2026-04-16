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
    `java-library`
    alias(libs.plugins.shadow)
}

tasks.build {
    finalizedBy(tasks.shadowJar)
}

dependencies {
    implementation(project(":FightSystem:FightSystem_Core"))
    implementation(project(":FightSystem:FightSystem_8"))
    implementation(project(":FightSystem:FightSystem_9"))
    implementation(project(":FightSystem:FightSystem_10"))
    implementation(project(":FightSystem:FightSystem_12"))
    implementation(project(":FightSystem:FightSystem_14"))
    implementation(project(":FightSystem:FightSystem_15"))
    implementation(project(":FightSystem:FightSystem_18"))
    implementation(project(":FightSystem:FightSystem_19"))
    implementation(project(":FightSystem:FightSystem_20"))
    implementation(project(":FightSystem:FightSystem_21"))
}

tasks.register<FightServer>("WarGear20") {
    group = "run"
    description = "Run a WarGear 1.20 Fight Server"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":FightSystem:shadowJar")
    template = "WarGear20"
    worldName = "arenas/Pentraki"
    config = "WarGear20.yml"
}

tasks.register<FightServer>("HalloweenWS") {
    group = "run"
    description = "Run a Halloween 1.21 Fight Replay Server"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":FightSystem:shadowJar")
    template = "HalloweenWS"
    worldName = "arenas/Lucifus"
    config = "HalloweenWS.yml"
    replay = 179786
    jar = "/jars/paper-1.21.6.jar"
}

tasks.register<FightServer>("WarGear21") {
    group = "run"
    description = "Run a WarGear 1.21 Fight Server"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":FightSystem:shadowJar")
    template = "WarGear21"
    worldName = "arenas/Pentraki"
    config = "WarGear20.yml"
    jar = "/jars/paper-1.21.6.jar"
}

tasks.register<FightServer>("SpaceCraftDev20") {
    group = "run"
    description = "Run a SpaceCraftDev 1.20 Fight Server"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":FightSystem:shadowJar")
    template = "SpaceCraft20"
    worldName = "arenas/AS_Horizon"
    config = "SpaceCraftDev20.yml"
}

tasks.register<FightServer>("QuickGear20") {
    group = "run"
    description = "Run a QuickGear 1.20 Fight Server"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":FightSystem:shadowJar")
    template = "QuickGear20"
    worldName = "arenas/WarGearPark"
    config = "QuickGear20.yml"
}

tasks.register<FightServer>("MiniWarGear20") {
    group = "run"
    description = "Run a MiniWarGear 1.20 Fight Server"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":FightSystem:shadowJar")
    template = "MiniWarGear20"
    worldName = "arenas/NightTown"
    config = "MiniWarGear20.yml"
}
