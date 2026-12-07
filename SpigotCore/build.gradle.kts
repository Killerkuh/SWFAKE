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
    `java-test-fixtures`
    deploy
    steamwar.assayer
}

deploy {
    artifact(tasks.shadowJar)
}

tasks.build {
    finalizedBy(tasks.shadowJar)
}

// Helpers for the plugin tests of all projects, see steamwar.assayer
kotlin.sourceSets.named("testFixtures") {
    kotlin.srcDirs("testfixtures/")
}

dependencies {
    testFixturesCompileOnly(project(":CommonCore:SQL"))
    testFixturesImplementation(libs.sqlite)

    api(project(":CommonCore"))
    api(project(":CommandFramework"))
    api(project(":SpigotCore:SpigotCore_Main"))
}
