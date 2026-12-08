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
    artifact(tasks.shadowJar)
}

tasks.build {
    finalizedBy(tasks.shadowJar)
}

// Velocity is compiled for Java 25, so the proxy plugins are too
java {
    sourceCompatibility = JavaVersion.toVersion(25)
    targetCompatibility = JavaVersion.toVersion(25)
}

tasks.compileJava {
    javaCompiler = javaToolchains.compilerFor { languageVersion = JavaLanguageVersion.of(25) }
}

dependencies {
    compileOnly(libs.classindex)
    annotationProcessor(libs.classindex)

    annotationProcessor(libs.velocityapi)
    compileOnly(libs.velocity)
    compileOnly(libs.viaapi)
    compileOnly(libs.viavelocity)

    compileOnly(project(":VelocityCore:Persistent", "default"))
    compileOnly(project(":VelocityCore:Dependencies", "default"))

    implementation(project(":CommonCore"))
    implementation(project(":CommandFramework"))
}

tasks.register<VelocityServer>("DevVelocity") {
    group = "run"
    description = "Run a Dev Velocity"
    dependsOn(":VelocityCore:shadowJar")
    dependsOn(":VelocityCore:Persistent:jar")
    dependsOn(":VelocityCore:Dependencies:shadowJar")
    template = "DevVelocity"
    packetDecodeLogging=true
}
