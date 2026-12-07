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
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

data class ErrorGroup(
    val id: Int,
    val fingerprint: String,
    val exceptionClass: String?,
    val title: String,
    val module: String?,
    val firstSeen: Instant,
    val lastSeen: Instant,
    val count: Long,
    val status: ErrorStatus,
    val giteaIssue: Int?
)

data class ErrorEvent(
    val time: Instant,
    val source: ErrorSource,
    val server: String,
    val version: String?,
    val level: String,
    val logger: String?,
    val thread: String,
    val user: Int?,
    val playerCount: Int?,
    val tps: Double?,
    val message: String,
    val stackTrace: String,
    val context: String
)

/**
 * Links error groups to Gitea issues. Used by the issue sync on the proxy.
 */
object ErrorIssue {

    /**
     * @return open groups without issue that occurred since [since], oldest first
     */
    @JvmStatic
    fun withoutIssue(since: Instant, limit: Int): List<ErrorGroup> =
        useDb {
            ErrorGroupTable.selectAll()
                .where { (ErrorGroupTable.status eq ErrorStatus.OPEN) and ErrorGroupTable.giteaIssue.isNull() and (ErrorGroupTable.lastSeen greaterEq since) }
                .orderBy(ErrorGroupTable.lastSeen)
                .limit(limit)
                .map(::toGroup)
        }

    /**
     * @return all groups with issue
     */
    @JvmStatic
    fun withIssue(): List<ErrorGroup> =
        useDb {
            ErrorGroupTable.selectAll()
                .where { ErrorGroupTable.giteaIssue.isNotNull() }
                .map(::toGroup)
        }

    /**
     * @return the newest events of the group, newest first
     */
    @JvmStatic
    fun events(group: Int, limit: Int): List<ErrorEvent> =
        useDb {
            ErrorEventTable.selectAll()
                .where { ErrorEventTable.group eq group }
                .orderBy(ErrorEventTable.time, SortOrder.DESC)
                .limit(limit)
                .map {
                    ErrorEvent(
                        it[ErrorEventTable.time],
                        it[ErrorEventTable.origin],
                        it[ErrorEventTable.server],
                        it[ErrorEventTable.version],
                        it[ErrorEventTable.level],
                        it[ErrorEventTable.logger],
                        it[ErrorEventTable.thread],
                        it[ErrorEventTable.user]?.value,
                        it[ErrorEventTable.playerCount],
                        it[ErrorEventTable.tps],
                        it[ErrorEventTable.message],
                        it[ErrorEventTable.stackTrace],
                        it[ErrorEventTable.context]
                    )
                }
        }

    /**
     * Links the group to the issue, or unlinks it with `null`.
     */
    @JvmStatic
    fun setIssue(group: Int, issue: Int?) {
        useDb {
            ErrorGroupTable.update({ ErrorGroupTable.id eq group }) {
                it[giteaIssue] = issue
            }
        }
    }

    /**
     * Marks the group resolved, unless it occurred after [closed].
     */
    @JvmStatic
    fun resolve(group: Int, closed: Instant) {
        useDb {
            ErrorGroupTable.update({ (ErrorGroupTable.id eq group) and (ErrorGroupTable.status eq ErrorStatus.OPEN) and (ErrorGroupTable.lastSeen lessEq closed) }) {
                it[status] = ErrorStatus.RESOLVED
            }
        }
    }

    /**
     * Marks an open group ignored, new occurrences are only counted.
     */
    @JvmStatic
    fun ignore(group: Int) {
        useDb {
            ErrorGroupTable.update({ (ErrorGroupTable.id eq group) and (ErrorGroupTable.status eq ErrorStatus.OPEN) }) {
                it[status] = ErrorStatus.IGNORED
            }
        }
    }

    /**
     * Marks a resolved or ignored group open again.
     */
    @JvmStatic
    fun reopen(group: Int) {
        useDb {
            ErrorGroupTable.update({ (ErrorGroupTable.id eq group) and (ErrorGroupTable.status inList listOf(ErrorStatus.RESOLVED, ErrorStatus.IGNORED)) }) {
                it[status] = ErrorStatus.OPEN
            }
        }
    }

    private fun toGroup(row: ResultRow) =
        ErrorGroup(
            row[ErrorGroupTable.id].value,
            row[ErrorGroupTable.fingerprint],
            row[ErrorGroupTable.exceptionClass],
            row[ErrorGroupTable.title],
            row[ErrorGroupTable.module],
            row[ErrorGroupTable.firstSeen],
            row[ErrorGroupTable.lastSeen],
            row[ErrorGroupTable.count],
            row[ErrorGroupTable.status],
            row[ErrorGroupTable.giteaIssue]
        )
}
