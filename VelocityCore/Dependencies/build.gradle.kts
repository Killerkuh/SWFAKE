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
    steamwar.kotlin
    alias(libs.plugins.shadow)
    deploy
}

deploy {
    artifact(tasks.shadowJar, "DependenciesVelocityCore.jar")
}

tasks.shadowJar {
    exclude("META-INF/*")
    exclude("org/sqlite/native/FreeBSD/**', 'org/sqlite/native/Mac/**', 'org/sqlite/native/Windows/**', 'org/sqlite/native/Linux-Android/**', 'org/sqlite/native/Linux-Musl/**")
    exclude("org/sqlite/native/Linux/aarch64/**', 'org/sqlite/native/Linux/arm/**', 'org/sqlite/native/Linux/armv6/**', 'org/sqlite/native/Linux/armv7/**', 'org/sqlite/native/Linux/ppc64/**', 'org/sqlite/native/Linux/x86/**")
    exclude("org/slf4j/**")
    //https://imperceptiblethoughts.com/shadow/configuration/minimizing/
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

tasks.build {
    finalizedBy(tasks.shadowJar)
}

// Velocity is compiled for Java 25, so the proxy plugins are too
kotlin {
    jvmToolchain(25)
}

java {
    sourceCompatibility = JavaVersion.toVersion(25)
    targetCompatibility = JavaVersion.toVersion(25)
}

dependencies {
    compileOnly(libs.velocity)
    annotationProcessor(libs.velocityapi)

    implementation(libs.jda) {
        exclude(module = "opus-java")
    }

    implementation(libs.sqlite)
    implementation(libs.mysql)
    implementation(libs.hikari)

    implementation(libs.msgpack)

    implementation(libs.nbt)

    implementation(libs.exposedCore)
    implementation(libs.exposedDao)
    implementation(libs.exposedJdbc)
    implementation(libs.exposedTime)
}