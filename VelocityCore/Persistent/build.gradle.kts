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
    alias(libs.plugins.shadow)
    deploy
}

deploy {
    artifact(tasks.shadowJar, "PersistentVelocityCore.jar")
}

dependencies {
    compileOnly(libs.velocity)
    annotationProcessor(libs.velocityapi)

    // Shaded, not relocated (shadow 8.1.1 cannot relocate Java 21 classes). VelocityCore ships its own copy:
    // Velocity's plugin classloaders look in their own jar first, so each plugin uses its own Result.
    // Result therefore must not appear in Persistent's public API.
    implementation(project(":Result"))
}

tasks.build {
    dependsOn(tasks.shadowJar)
}