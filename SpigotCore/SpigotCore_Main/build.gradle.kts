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
    steamwar.java
    mixins
}

tasks.compileJava {
    options.isWarnings = false
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(
        listOf(
            "--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED"
        )
    )
}

tasks.withType<Test>().configureEach {
    jvmArgs("--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED")
}

dependencies {
    compileOnly(libs.classindex)
    annotationProcessor(libs.classindex)
    compileOnly(project(":CommonCore", "default"))
    compileOnly(project(":CommandFramework", "default"))
    compileOnly(project(":SpigotCore:CRIUDummy", "default"))

    compileOnly(libs.fawe)

    compileOnly(libs.paperapi)
    compileOnly(libs.nms)
    compileOnly(libs.authlib)
    compileOnly(libs.datafixer)
    compileOnly(libs.netty)
    compileOnly(libs.brigadier)
    compileOnly(libs.fastutil)
}

mixins {
    fromCatalog(libs.nms, libs.fawe)
}
