/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2024  SteamWar.de-Serverteam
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
    implementation(project(":SpigotCore"))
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
}
