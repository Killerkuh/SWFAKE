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
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Aggregates the [ErrorInboxTable] of all servers, including the rows [LegacyExceptionImport] takes over from the
 * legacy servers, into [ErrorGroupTable] and [ErrorEventTable]. Runs on the proxy only.
 */
object ErrorAggregator {
    private const val BATCH_SIZE = 1000
    private const val SAMPLES_PER_BATCH = 5
    private const val EVENTS_PER_GROUP = 50L
    internal val eventRetention = Duration.ofDays(30)
    private val retentionInterval = Duration.ofHours(1)

    private val processing = AtomicBoolean()
    private var lastRetention = Instant.EPOCH

    /**
     * Aggregates up to [BATCH_SIZE] inbox entries and removes them from the inbox. Skips if the last run is still busy.
     */
    @JvmStatic
    fun process() {
        if (!processing.compareAndSet(false, true)) return

        try {
            LegacyExceptionImport.process()
            useDb {
                val entries = ErrorInboxTable.selectAll()
                    .orderBy(ErrorInboxTable.id)
                    .limit(BATCH_SIZE)
                    .toList()

                entries.groupBy { it[ErrorInboxTable.fingerprint] }.forEach { (fingerprint, occurrences) ->
                    aggregate(fingerprint, occurrences)
                }

                entries.lastOrNull()?.let { last ->
                    ErrorInboxTable.deleteWhere { ErrorInboxTable.id lessEq last[ErrorInboxTable.id].value }
                }

                val now = Instant.now()
                if (Duration.between(lastRetention, now) > retentionInterval) {
                    lastRetention = now
                    ErrorEventTable.deleteWhere { ErrorEventTable.time lessEq now.minus(eventRetention) }
                }
            }
        } finally {
            processing.set(false)
        }
    }

    private fun aggregate(fingerprint: String, occurrences: List<ResultRow>) {
        val first = occurrences.first()
        val count = occurrences.sumOf { it[ErrorInboxTable.occurrences].toLong() }
        val firstSeen = occurrences.minOf { it[ErrorInboxTable.time] }
        val lastSeen = occurrences.maxOf { it[ErrorInboxTable.time] }

        ErrorGroupTable.upsert(onUpdate = {
            it[ErrorGroupTable.count] = ErrorGroupTable.count + count
            it[ErrorGroupTable.lastSeen] = lastSeen
        }) {
            it[ErrorGroupTable.fingerprint] = fingerprint
            it[ErrorGroupTable.exceptionClass] = first[ErrorInboxTable.exceptionClass]
            it[ErrorGroupTable.title] = first[ErrorInboxTable.title]
            it[ErrorGroupTable.module] = first[ErrorInboxTable.module]
            it[ErrorGroupTable.firstSeen] = firstSeen
            it[ErrorGroupTable.lastSeen] = lastSeen
            it[ErrorGroupTable.count] = count
            it[ErrorGroupTable.status] = ErrorStatus.OPEN
        }

        val group = ErrorGroupTable.select(ErrorGroupTable.id, ErrorGroupTable.status)
            .where { ErrorGroupTable.fingerprint eq fingerprint }
            .single()
        val groupId = group[ErrorGroupTable.id]
        when (group[ErrorGroupTable.status]) {
            ErrorStatus.IGNORED -> return
            ErrorStatus.RESOLVED -> ErrorGroupTable.update({ ErrorGroupTable.id eq groupId }) {
                it[ErrorGroupTable.status] = ErrorStatus.OPEN
            }
            ErrorStatus.OPEN -> Unit
        }

        ErrorEventTable.batchInsert(occurrences.take(SAMPLES_PER_BATCH), shouldReturnGeneratedValues = false) { entry ->
            this[ErrorEventTable.group] = groupId
            this[ErrorEventTable.time] = entry[ErrorInboxTable.time]
            this[ErrorEventTable.origin] = entry[ErrorInboxTable.origin]
            this[ErrorEventTable.server] = entry[ErrorInboxTable.server]
            this[ErrorEventTable.version] = entry[ErrorInboxTable.version]
            this[ErrorEventTable.level] = entry[ErrorInboxTable.level]
            this[ErrorEventTable.logger] = entry[ErrorInboxTable.logger]
            this[ErrorEventTable.thread] = entry[ErrorInboxTable.thread]
            this[ErrorEventTable.user] = entry[ErrorInboxTable.user]
            this[ErrorEventTable.playerCount] = entry[ErrorInboxTable.playerCount]
            this[ErrorEventTable.tps] = entry[ErrorInboxTable.tps]
            this[ErrorEventTable.message] = entry[ErrorInboxTable.message]
            this[ErrorEventTable.stackTrace] = entry[ErrorInboxTable.stackTrace]
            this[ErrorEventTable.context] = entry[ErrorInboxTable.context]
        }

        val oldestKept = ErrorEventTable.select(ErrorEventTable.id)
            .where { ErrorEventTable.group eq groupId }
            .orderBy(ErrorEventTable.id, SortOrder.DESC)
            .limit(1)
            .offset(EVENTS_PER_GROUP - 1)
            .singleOrNull()
            ?.get(ErrorEventTable.id)
        if (oldestKept != null) {
            ErrorEventTable.deleteWhere { (ErrorEventTable.group eq groupId) and (ErrorEventTable.id less oldestKept.value) }
        }
    }
}
