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
    deploy
    steamwar.assayer
}

deploy {
    artifact(tasks.shadowJar)
}

// The specs run the shadow jar, a finalizer of build would run after them
tasks.assemble {
    dependsOn(tasks.shadowJar)
}

assayer {
    // A Bauwelt is named after the user id of its owner, user 1 is the first test player
    worldName = "1"
}

dependencies {
    implementation(project(":BauSystem:BauSystem_RegionFixed"))
    implementation(project(":BauSystem:BauSystem_Main"))

    // The specs use the server classes, Paper runs them Mojang-mapped like the steamwar spigot jar
    testCompileOnly(libs.nms)
}

tasks.register<DevServer>("DevBau21") {
    group = "run"
    description = "Run a 1.21 Dev Bau"
    dependsOn(":SpigotCore:shadowJar")
    dependsOn(":BauSystem:shadowJar")
    dependsOn(":SchematicSystem:shadowJar")
    dependsOn(":KotlinCore:shadowJar")
    template = "Bau21"
}
