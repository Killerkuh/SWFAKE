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

import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LegacyExceptionTest {

    @Test
    fun printedStackTraceMatchesThrowable() {
        val throwable = RuntimeException("Wrapper 1", failInHelper())
        val printed = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()

        val fromThrowable = ErrorFingerprint.of("", throwable)
        val fromText = ErrorFingerprint.ofStackTrace("", printed)
        assertEquals(fromThrowable.hash, fromText.hash)
        assertEquals("java.lang.IllegalStateException", fromText.exceptionClass)
        assertEquals("IllegalStateException in LegacyExceptionTest.failInHelper", fromText.title)
        assertEquals("sql", fromText.module)
    }

    @Test
    fun rootCauseIsLastCausedByWithoutLineNumbersAndDigits() {
        val first = """
            java.lang.RuntimeException: Wrapper
            	at de.steamwar.core.Outer.run(Outer.java:10)
            Caused by: java.lang.NullPointerException: Player 123 not found
            	at java.base/java.util.Objects.requireNonNull(Objects.java:209)
            	at app//de.steamwar.fightsystem.Fight2.start(Fight2.java:42)
            	... 1 more
        """.trimIndent()
        val second = first.replace("123", "456").replace(":42)", ":43)").replace("Wrapper", "Other")

        val fingerprint = ErrorFingerprint.ofStackTrace("", first)
        assertEquals(fingerprint.hash, ErrorFingerprint.ofStackTrace("", second).hash)
        assertEquals("java.lang.NullPointerException", fingerprint.exceptionClass)
        assertEquals("NullPointerException in Fight2.start", fingerprint.title)
        assertEquals("fightsystem", fingerprint.module)
        assertEquals(ErrorFingerprint.ofStackTrace("", first.replace("Fight2.start", "Fight3.start")).hash, fingerprint.hash)
    }

    @Test
    fun withoutFramesTheMessageIsUsed() {
        val empty = ErrorFingerprint.ofStackTrace("Server hung for 1234.5ms", "")
        val noFrames = ErrorFingerprint.ofStackTrace("Server hung for 99.1ms", "12 34 BLOCK 5")
        assertEquals(empty.hash, noFrames.hash)
        assertEquals(ErrorFingerprint.of("Server hung for #.#ms", null).hash, empty.hash)
        assertNull(empty.exceptionClass)
        assertEquals("Server hung for #.#ms", empty.title)
    }

    @Test
    fun spigotMetadataIsSplitOff() {
        val exception = LegacyException(
            "Could not pass event 12\nsecond line\nPlayers: Alice Bob \nWorlds: world arena \nServer: git-Spigot-1.12.2 (MC: 1.12.2)\nCWD: /servers/Arena12",
            ""
        )

        assertEquals("Could not pass event 12\nsecond line", exception.message)
        assertEquals(ErrorSource.SPIGOT, exception.source)
        assertEquals("git-Spigot-1.12.2 (MC: 1.12.2)", exception.version)
        assertEquals(2, exception.playerCount)
        assertEquals(mapOf("cwd" to "/servers/Arena12", "players" to listOf("Alice", "Bob"), "worlds" to listOf("world", "arena")), exception.context)
        assertEquals("Could not pass event #", exception.fingerprint.title)
    }

    @Test
    fun velocityAndWebsiteMetadataIsSplitOff() {
        val velocity = LegacyException("Read failed\nServers: Lobby(Alice ) Arena() \nCWD: /proxy", "")
        assertEquals("Read failed", velocity.message)
        assertEquals(ErrorSource.VELOCITY, velocity.source)
        assertEquals(mapOf("cwd" to "/proxy", "servers" to "Lobby(Alice ) Arena()"), velocity.context)

        val website = LegacyException("Auth failed\n\nWebsiteApi\nCWD: /website", "")
        assertEquals("Auth failed", website.message)
        assertEquals(ErrorSource.WEBSITE, website.source)
    }

    private fun failInHelper(): IllegalStateException =
        IllegalStateException("Failure 7")
}
