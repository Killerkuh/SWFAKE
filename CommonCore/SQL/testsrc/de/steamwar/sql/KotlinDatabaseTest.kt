/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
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

package de.steamwar.sql

import de.steamwar.sql.internal.KotlinDatabase
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.sql.DriverPropertyInfo
import java.sql.SQLException
import java.util.*
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class KotlinDatabaseTest {

    /** Stands in for the Connector/J 5.1 that old servers bundle and register before ours. */
    private class ServerDriver : Driver {
        var used = false

        override fun connect(url: String, info: Properties): Connection? {
            used = true
            throw SQLException("server driver used")
        }

        override fun acceptsURL(url: String) = url.startsWith("jdbc:mysql:")
        override fun getPropertyInfo(url: String, info: Properties) = emptyArray<DriverPropertyInfo>()
        override fun getMajorVersion() = 5
        override fun getMinorVersion() = 1
        override fun jdbcCompliant() = false
        override fun getParentLogger(): Logger = throw UnsupportedOperationException()
    }

    @Test
    fun connectsWithBundledDriverWhenServerDriverIsRegisteredFirst() {
        val url = "jdbc:mysql://127.0.0.1:1/steamwar?connectTimeout=500"
        val registered = DriverManager.getDrivers().toList()
        registered.forEach(DriverManager::deregisterDriver)
        val serverDriver = ServerDriver()
        DriverManager.registerDriver(serverDriver)
        try {
            assertSame(serverDriver, DriverManager.getDriver(url))

            val connect = KotlinDatabase.directConnection(url, "user", "password")
            val e = assertFailsWith<SQLException> { connect() }

            assertFalse(serverDriver.used)
            assertTrue(e.javaClass.name.startsWith("com.mysql.cj."), e.javaClass.name)
        } finally {
            DriverManager.deregisterDriver(serverDriver)
            registered.forEach(DriverManager::registerDriver)
        }
    }
}
