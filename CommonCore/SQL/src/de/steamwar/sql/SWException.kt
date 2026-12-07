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

package de.steamwar.sql

import de.steamwar.sql.internal.useDb
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.javatime.CurrentTimestamp
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.upsert
import java.io.File
import java.security.MessageDigest

object ExceptionTable : IntIdTable("Exception") {
    val time = timestamp("Time").defaultExpression(CurrentTimestamp)
    val server = text("Server")
    val message = text("Message")
    val stackTrace = text("StackTrace")
    val fingerprint = varchar("Fingerprint", 40).nullable().uniqueIndex()
    val count = integer("Count").default(1)
    val lastSeen = timestamp("LastSeen").defaultExpression(CurrentTimestamp)
}

class SWException {
    companion object {
        val cwd = System.getProperty("user.dir")
        val serverName = File(cwd).name

        @JvmStatic
        fun init() =
            Unit

        @JvmStatic
        fun log(message: String, stacktrace: String) =
            useDb {
                ExceptionTable.insert {
                    it[ExceptionTable.server] = serverName
                    it[ExceptionTable.message] = generateMessage(message)
                    it[ExceptionTable.stackTrace] = stacktrace
                }

                Unit
            }

        /**
         * Logs an error grouped by its fingerprint. A repeated error only increments Count and updates LastSeen
         * instead of adding a new row.
         */
        @JvmStatic
        fun logError(message: String, stacktrace: String) =
            useDb {
                ExceptionTable.upsert(onUpdate = {
                    it[ExceptionTable.count] = ExceptionTable.count + 1
                    it[ExceptionTable.lastSeen] = CurrentTimestamp
                }) {
                    it[ExceptionTable.server] = serverName
                    it[ExceptionTable.message] = generateMessage(message)
                    it[ExceptionTable.stackTrace] = stacktrace
                    it[ExceptionTable.fingerprint] = fingerprint(message, stacktrace)
                }

                Unit
            }

        @JvmStatic
        fun logGetId(message: String, stacktrace: String) =
            useDb {
                ExceptionTable.insertAndGetId {
                    it[ExceptionTable.server] = serverName
                    it[ExceptionTable.message] = generateMessage(message)
                    it[ExceptionTable.stackTrace] = stacktrace
                }.value
            }

        /**
         * Hashes the stack frames and exception classes without exception messages, so variable data like
         * player names or coordinates doesn't split one error into several groups. Without a stacktrace the
         * message with digits removed is used.
         */
        private fun fingerprint(message: String, stacktrace: String): String {
            val signature = if (stacktrace.isBlank()) {
                message.replace(Regex("\\d+"), "#")
            } else {
                stacktrace.lineSequence()
                    .map { it.trim().removePrefix("Caused by: ").removePrefix("Suppressed: ") }
                    .filter { it.isNotEmpty() && !it.startsWith("...") }
                    .joinToString("\n") { if (it.startsWith("at ")) it else it.substringBefore(':') }
            }

            return MessageDigest.getInstance("SHA-1")
                .digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }

        fun generateMessage(message: String): String {
            val msgBuilder = StringBuilder(message)
            SQLWrapper.impl.additionalExceptionMetadata(msgBuilder)
            msgBuilder.append("\nCWD: ").append(cwd)
            return msgBuilder.toString()
        }
    }
}