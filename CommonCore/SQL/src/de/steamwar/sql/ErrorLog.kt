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
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import java.io.PrintWriter
import java.io.StringWriter
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import java.util.logging.Logger

/**
 * One problem: all occurrences of the same error share a fingerprint and are counted here.
 */
object ErrorGroupTable : IntIdTable("ErrorGroup", "ErrorGroupId") {
    val fingerprint = varchar("Fingerprint", 40).uniqueIndex()
    val exceptionClass = varchar("ExceptionClass", 255).nullable()
    val title = varchar("Title", 255)
    val module = varchar("Module", 64).nullable()
    val firstSeen = timestamp("FirstSeen")
    val lastSeen = timestamp("LastSeen").index()
    val count = long("Count")
    val status = enumerationByName("Status", 16, ErrorStatus::class).index()
}

/**
 * One sampled occurrence of an error group with the state of the server at that moment.
 */
object ErrorEventTable : IntIdTable("ErrorEvent", "ErrorEventId") {
    val group = reference("ErrorGroupId", ErrorGroupTable).index()
    val time = timestamp("Time").index()
    val origin = enumerationByName("Source", 16, ErrorSource::class)
    val server = varchar("Server", 255).index()
    val version = varchar("Version", 255).nullable()
    val level = varchar("Level", 16)
    val logger = varchar("Logger", 255).nullable()
    val thread = varchar("Thread", 255)
    val user = reference("UserId", SteamwarUserTable).nullable().index()
    val playerCount = integer("PlayerCount").nullable()
    val tps = double("Tps").nullable()
    val message = text("Message")
    val stackTrace = mediumText("StackTrace")
    val context = text("Context")
}

enum class ErrorStatus {
    OPEN,
    RESOLVED,
    IGNORED,
}

enum class ErrorSource {
    SPIGOT,
    VELOCITY,
    WEBSITE,
}

/**
 * State of the reporting platform, collected on the reporting thread.
 */
class ErrorEnvironment(
    val source: ErrorSource,
    val server: String,
    val version: String?,
    val playerCount: Int?,
    val tps: Double?,
    val context: Map<String, Any?>
)

class ErrorReport @JvmOverloads constructor(
    val level: String,
    val logger: String?,
    val message: String,
    val throwable: Throwable?,
    val user: Int? = null,
    val context: Map<String, Any?> = emptyMap()
) {
    val time: Instant = Instant.now()
    val thread: String = Thread.currentThread().name
    val environment: ErrorEnvironment = SQLWrapper.impl.errorEnvironment()
}

object ErrorLog {
    private const val QUEUE_SIZE = 1000
    private const val FLUSH_INTERVAL_MS = 5000L
    private const val SAMPLES_PER_FLUSH = 5
    private const val EVENTS_PER_GROUP = 50L
    private const val SIGNIFICANT_FRAMES = 5
    private val eventRetention = Duration.ofDays(30)
    private val retentionInterval = Duration.ofHours(1)

    private val queue = ArrayBlockingQueue<ErrorReport>(QUEUE_SIZE)
    private val dropped = AtomicInteger()
    private val stopSignal = Object()
    private val logger = Logger.getLogger("ErrorLog")
    private val digits = Regex("\\d+")

    @Volatile
    private var writer: Thread? = null

    @Volatile
    private var running = false
    private var lastRetention = Instant.EPOCH

    /**
     * Loads the class early, so reporting still works when the plugin class loader is already closed.
     */
    @JvmStatic
    fun init() =
        Unit

    /**
     * Queues the report, the writer thread stores it within a few seconds.
     */
    @JvmStatic
    fun report(report: ErrorReport) {
        if (Thread.currentThread() === writer) return

        start()
        if (!queue.offer(report)) dropped.incrementAndGet()
    }

    /**
     * Stores the report on the calling thread, for reports right before a hard stop.
     */
    @JvmStatic
    fun reportNow(report: ErrorReport) {
        write(listOf(report))
    }

    /**
     * Stops the writer thread after storing all queued reports.
     */
    @JvmStatic
    fun stop() {
        val thread = writer ?: return
        synchronized(stopSignal) {
            running = false
            stopSignal.notifyAll()
        }
        thread.join(FLUSH_INTERVAL_MS)
        writer = null
    }

    @Synchronized
    private fun start() {
        if (writer != null) return

        running = true
        writer = Thread(::run, "SteamWar ErrorLog").apply {
            isDaemon = true
            start()
        }
    }

    private fun run() {
        while (running) {
            synchronized(stopSignal) {
                if (running) stopSignal.wait(FLUSH_INTERVAL_MS)
            }
            flush()
        }
    }

    private fun flush() {
        val reports = mutableListOf<ErrorReport>()
        queue.drainTo(reports)
        val droppedReports = dropped.getAndSet(0)
        if (droppedReports > 0) {
            logger.log(Level.WARNING, "Dropped $droppedReports error reports, queue was full")
        }
        if (reports.isEmpty()) return

        try {
            write(reports)
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Could not store ${reports.size} error reports", e)
        }
    }

    private fun write(reports: List<ErrorReport>) {
        val groups = reports.groupBy { Fingerprint(it) }

        useDb {
            groups.forEach { (fingerprint, occurrences) ->
                val firstSeen = occurrences.first().time
                val lastSeen = occurrences.last().time
                ErrorGroupTable.upsert(onUpdate = {
                    it[ErrorGroupTable.count] = ErrorGroupTable.count + occurrences.size.toLong()
                    it[ErrorGroupTable.lastSeen] = lastSeen
                }) {
                    it[ErrorGroupTable.fingerprint] = fingerprint.hash
                    it[ErrorGroupTable.exceptionClass] = fingerprint.exceptionClass
                    it[ErrorGroupTable.title] = fingerprint.title
                    it[ErrorGroupTable.module] = fingerprint.module
                    it[ErrorGroupTable.firstSeen] = firstSeen
                    it[ErrorGroupTable.lastSeen] = lastSeen
                    it[ErrorGroupTable.count] = occurrences.size.toLong()
                    it[ErrorGroupTable.status] = ErrorStatus.OPEN
                }

                val group = ErrorGroupTable.select(ErrorGroupTable.id, ErrorGroupTable.status)
                    .where { ErrorGroupTable.fingerprint eq fingerprint.hash }
                    .single()
                val groupId = group[ErrorGroupTable.id]
                when (group[ErrorGroupTable.status]) {
                    ErrorStatus.IGNORED -> return@forEach
                    ErrorStatus.RESOLVED -> ErrorGroupTable.update({ ErrorGroupTable.id eq groupId }) {
                        it[ErrorGroupTable.status] = ErrorStatus.OPEN
                    }
                    ErrorStatus.OPEN -> Unit
                }

                ErrorEventTable.batchInsert(occurrences.take(SAMPLES_PER_FLUSH), shouldReturnGeneratedValues = false) { report ->
                    val environment = report.environment
                    this[ErrorEventTable.group] = groupId
                    this[ErrorEventTable.time] = report.time
                    this[ErrorEventTable.origin] = environment.source
                    this[ErrorEventTable.server] = environment.server.take(255)
                    this[ErrorEventTable.version] = environment.version?.take(255)
                    this[ErrorEventTable.level] = report.level.take(16)
                    this[ErrorEventTable.logger] = report.logger?.take(255)
                    this[ErrorEventTable.thread] = report.thread.take(255)
                    this[ErrorEventTable.user] = report.user?.let { EntityID(it, SteamwarUserTable) }
                    this[ErrorEventTable.playerCount] = environment.playerCount
                    this[ErrorEventTable.tps] = environment.tps
                    this[ErrorEventTable.message] = report.message
                    this[ErrorEventTable.stackTrace] = report.throwable?.let(::stackTraceOf) ?: ""
                    this[ErrorEventTable.context] = toJson(environment.context + report.context)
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

            val now = Instant.now()
            if (Duration.between(lastRetention, now) > retentionInterval) {
                lastRetention = now
                ErrorEventTable.deleteWhere { ErrorEventTable.time lessEq now.minus(eventRetention) }
            }
        }
    }

    private fun stackTraceOf(throwable: Throwable): String {
        val writer = StringWriter()
        throwable.printStackTrace(PrintWriter(writer))
        return writer.toString()
    }

    private fun toJson(value: Any?): String =
        when (value) {
            null -> "null"
            is Number, is Boolean -> value.toString()
            is Map<*, *> -> value.entries.joinToString(",", "{", "}") { "${toJson(it.key.toString())}:${toJson(it.value)}" }
            is Iterable<*> -> value.joinToString(",", "[", "]") { toJson(it) }
            else -> value.toString().let { string ->
                buildString {
                    append('"')
                    string.forEach { char ->
                        when {
                            char == '"' -> append("\\\"")
                            char == '\\' -> append("\\\\")
                            char < ' ' -> append(String.format("\\u%04x", char.code))
                            else -> append(char)
                        }
                    }
                    append('"')
                }
            }
        }

    /**
     * Groups errors by the root cause class and its first steamwar frames, without line numbers, numbers in
     * names or exception messages, so variable data doesn't split one problem into several groups. Errors
     * without throwable are grouped by their message with numbers removed.
     */
    private class Fingerprint(report: ErrorReport) {
        val hash: String
        val exceptionClass: String?
        val title: String
        val module: String?

        init {
            val throwable = report.throwable
            val signature: String
            if (throwable == null) {
                val message = report.message.replace(digits, "#")
                signature = "message:$message"
                exceptionClass = null
                title = message.ifBlank { "Empty message" }.take(255)
                module = null
            } else {
                var root: Throwable = throwable
                while (root.cause != null && root.cause !== root) {
                    root = root.cause!!
                }

                val frames = root.stackTrace.toList()
                val steamwarFrames = frames.filter { it.className.startsWith("de.steamwar.") }
                val significant = steamwarFrames.ifEmpty { frames }.take(SIGNIFICANT_FRAMES)
                signature = root.javaClass.name + significant.joinToString("") {
                    "\n${it.className}.${it.methodName}".replace(digits, "#")
                }

                exceptionClass = root.javaClass.name.take(255)
                val location = significant.firstOrNull()
                title = (if (location == null) root.javaClass.simpleName else "${root.javaClass.simpleName} in ${location.className.substringAfterLast('.')}.${location.methodName}").take(255)
                module = steamwarFrames.firstOrNull()?.className?.split('.')?.getOrNull(2)?.take(64)
            }

            hash = MessageDigest.getInstance("SHA-1")
                .digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }

        override fun equals(other: Any?) = other is Fingerprint && other.hash == hash

        override fun hashCode() = hash.hashCode()
    }
}
