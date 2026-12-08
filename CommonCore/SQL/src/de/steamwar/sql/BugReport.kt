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

import de.steamwar.sql.internal.useDb
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.CurrentTimestamp
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.jdbc.insertAndGetId

object BugReportTable : IntIdTable("BugReport", "BugReportId") {
    val time = timestamp("Time").defaultExpression(CurrentTimestamp).index()
    val server = varchar("Server", 255)
    val user = reference("UserId", SteamwarUserTable).nullable().index()
    val message = text("Message")
    val details = mediumText("Details")
}

object BugReport {

    @JvmStatic
    fun create(server: String, user: SteamwarUser?, message: String, details: String): Int =
        useDb {
            BugReportTable.insertAndGetId {
                it[BugReportTable.server] = server.take(255)
                it[BugReportTable.user] = user?.id
                it[BugReportTable.message] = message
                it[BugReportTable.details] = details
            }.value
        }
}
