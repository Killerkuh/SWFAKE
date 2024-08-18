/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2024 SteamWar.de-Serverteam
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
}

tasks.shadowJar {
    exclude("META-INF/*")
    exclude("org/sqlite/native/FreeBSD/**', 'org/sqlite/native/Mac/**', 'org/sqlite/native/Windows/**', 'org/sqlite/native/Linux-Android/**', 'org/sqlite/native/Linux-Musl/**")
    exclude("org/sqlite/native/Linux/aarch64/**', 'org/sqlite/native/Linux/arm/**', 'org/sqlite/native/Linux/armv6/**', 'org/sqlite/native/Linux/armv7/**', 'org/sqlite/native/Linux/ppc64/**', 'org/sqlite/native/Linux/x86/**")
    exclude("org/slf4j/**")
    //https://imperceptiblethoughts.com/shadow/configuration/minimizing/
    minimize {
        exclude(project(":VelocityCore"))
        exclude(dependency("mysql:mysql-connector-java:.*"))
    }
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

tasks.build {
    finalizedBy(tasks.shadowJar)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    annotationProcessor(libs.velocityapi)
    compileOnly(libs.velocity)

    compileOnly(project(":VelocityCore:Persistent"))

    implementation(project(":CommonCore"))
    implementation(project(":CommandFramework"))

    implementation(libs.sqlite)
    implementation(libs.mysql)

    implementation(libs.jda) {
        exclude(module = "opus-java")
    }

    implementation(libs.msgpack)

    implementation(libs.apolloapi)
    implementation(libs.apollocommon)
}