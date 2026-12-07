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
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.max
import org.jetbrains.exposed.v1.core.min
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.exists
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Instant

/**
 * Error table the servers on `version/legacy` still write to. Only read and emptied by [LegacyExceptionImport].
 */
internal object ExceptionTable : IntIdTable("Exception") {
    val time = timestamp("Time")
    val server = text("Server")
    val message = text("Message")
    val stackTrace = text("StackTrace")
}

/**
 * Moves the rows of [ExceptionTable] into the [ErrorInboxTable], so errors of the legacy servers are aggregated like
 * all others. Rows older than the event retention stay in the table, their events would be deleted right away.
 */
internal object LegacyExceptionImport {

    private const val BATCH_SIZE = 500

    private var firstId: Int? = null
    private var tableExists: Boolean? = null

    /**
     * Imports up to [BATCH_SIZE] rows and deletes them in the same transaction. The caller prevents parallel runs.
     */
    fun process() {
        useDb {
            if (tableExists == null) tableExists = ExceptionTable.exists()
            if (tableExists != true) return@useDb

            val from = firstId ?: firstImportedId().also { firstId = it }
            val rows = ExceptionTable.selectAll()
                .where { ExceptionTable.id greaterEq from }
                .orderBy(ExceptionTable.id)
                .limit(BATCH_SIZE)
                .toList()
            if (rows.isEmpty()) return@useDb

            ErrorInboxTable.batchInsert(rows, shouldReturnGeneratedValues = false) { row ->
                val exception = LegacyException(row[ExceptionTable.message], row[ExceptionTable.stackTrace])
                val fingerprint = exception.fingerprint
                this[ErrorInboxTable.fingerprint] = fingerprint.hash
                this[ErrorInboxTable.exceptionClass] = fingerprint.exceptionClass
                this[ErrorInboxTable.title] = fingerprint.title
                this[ErrorInboxTable.module] = fingerprint.module
                this[ErrorInboxTable.occurrences] = 1
                this[ErrorInboxTable.time] = row[ExceptionTable.time]
                this[ErrorInboxTable.origin] = exception.source
                this[ErrorInboxTable.server] = row[ExceptionTable.server].take(255)
                this[ErrorInboxTable.version] = exception.version?.take(255)
                this[ErrorInboxTable.level] = "SEVERE"
                this[ErrorInboxTable.thread] = "unknown"
                this[ErrorInboxTable.playerCount] = exception.playerCount
                this[ErrorInboxTable.message] = exception.message
                this[ErrorInboxTable.stackTrace] = exception.stackTrace
                this[ErrorInboxTable.context] = ErrorLog.toJson(exception.context)
            }
            ExceptionTable.deleteWhere { ExceptionTable.id inList rows.map { it[ExceptionTable.id] } }
        }
    }

    /**
     * Runs once per proxy start: the first row within the event retention, or the next id if there is none yet.
     */
    private fun firstImportedId(): Int {
        val minId = ExceptionTable.id.min()
        val recent = ExceptionTable.select(minId)
            .where { ExceptionTable.time greaterEq Instant.now().minus(ErrorAggregator.eventRetention) }
            .single()[minId]
        if (recent != null) return recent.value

        val maxId = ExceptionTable.id.max()
        return (ExceptionTable.select(maxId).single()[maxId]?.value ?: 0) + 1
    }
}

/**
 * A row of [ExceptionTable] with the metadata that `SWException.generateMessage` appended split off the message.
 */
internal class LegacyException(rawMessage: String, val stackTrace: String) {

    val message: String
    val source: ErrorSource
    val version: String?
    val playerCount: Int?
    val context: Map<String, Any?>

    init {
        val context = mutableMapOf<String, Any?>()
        var message = rawMessage

        cwd.find(message)?.let {
            context["cwd"] = it.groupValues[1]
            message = message.removeRange(it.range)
        }

        val spigot = spigotMetadata.find(message)
        val velocity = velocityMetadata.find(message)
        when {
            spigot != null -> {
                val players = names(spigot.groupValues[1])
                context["players"] = players
                context["worlds"] = names(spigot.groupValues[2])
                message = message.removeRange(spigot.range)
                source = ErrorSource.SPIGOT
                version = spigot.groupValues[3]
                playerCount = players.size
            }
            velocity != null -> {
                context["servers"] = velocity.groupValues[1].trim()
                message = message.removeRange(velocity.range)
                source = ErrorSource.VELOCITY
                version = null
                playerCount = null
            }
            message.endsWith(WEBSITE_METADATA) -> {
                message = message.removeSuffix(WEBSITE_METADATA)
                source = ErrorSource.WEBSITE
                version = null
                playerCount = null
            }
            else -> {
                source = ErrorSource.SPIGOT
                version = null
                playerCount = null
            }
        }

        this.message = message
        this.context = context
    }

    val fingerprint: ErrorFingerprint
        get() = ErrorFingerprint.ofStackTrace(message.lineSequence().first(), stackTrace)

    private fun names(list: String) =
        list.split(' ').filter { it.isNotEmpty() }

    companion object {
        private const val WEBSITE_METADATA = "\n\nWebsiteApi"
        private val cwd = Regex("\nCWD: ([^\n]*)$")
        private val spigotMetadata = Regex("\nPlayers: ([^\n]*)\nWorlds: ([^\n]*)\nServer: ([^\n]*)$")
        private val velocityMetadata = Regex("\nServers: ([^\n]*)$")
    }
}
