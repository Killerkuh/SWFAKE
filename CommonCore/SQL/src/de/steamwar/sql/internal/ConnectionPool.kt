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

package de.steamwar.sql.internal

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.io.Closeable
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

/**
 * Pooled connections for [KotlinDatabase]. Only this class references HikariCP, so [KotlinDatabase] still loads on a
 * server without HikariCP on the classpath. Check [KotlinDatabase.poolAvailable] before touching it.
 */
internal object ConnectionPool {
    // Every server keeps its own pool, so the pools stay small and close idle connections again
    private const val MAX_CONNECTIONS = 8
    private val idleTimeout = TimeUnit.MINUTES.toMillis(1)
    private val connectionTimeout = TimeUnit.SECONDS.toMillis(10)

    fun create(url: String, driver: String, user: String, password: String): Pair<DataSource, Closeable> {
        val config = HikariConfig().apply {
            poolName = "SteamWar"
            jdbcUrl = url
            driverClassName = driver
            username = user
            this.password = password
            maximumPoolSize = MAX_CONNECTIONS
            minimumIdle = 0
            idleTimeout = this@ConnectionPool.idleTimeout
            connectionTimeout = this@ConnectionPool.connectionTimeout
            // Connect on the first query like before, instead of failing right here while the database is down
            initializationFailTimeout = -1
        }
        val dataSource = HikariDataSource(config)
        return dataSource to dataSource
    }
}
