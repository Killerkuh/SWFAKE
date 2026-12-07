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

import java.security.MessageDigest

/**
 * Groups errors by the root cause class and its first steamwar frames, without line numbers, numbers in names or
 * exception messages, so variable data doesn't split one problem into several groups. Errors without stack trace
 * are grouped by their message with numbers removed.
 */
internal class ErrorFingerprint private constructor(
    signature: String,
    val exceptionClass: String?,
    val title: String,
    val module: String?
) {

    val hash: String = MessageDigest.getInstance("SHA-1")
        .digest(signature.toByteArray())
        .joinToString("") { "%02x".format(it) }

    override fun equals(other: Any?) =
        other is ErrorFingerprint && other.hash == hash

    override fun hashCode() =
        hash.hashCode()

    private class Frame(val className: String, val methodName: String)

    companion object {
        private const val SIGNIFICANT_FRAMES = 5
        private const val CAUSED_BY = "Caused by: "
        private const val FRAME = "\tat "
        private val digits = Regex("\\d+")
        private val omittedFrames = Regex("^\t\\.\\.\\. (\\d+) more$")

        fun of(message: String, throwable: Throwable?): ErrorFingerprint {
            if (throwable == null) return ofMessage(message)

            var root: Throwable = throwable
            while (root.cause != null && root.cause !== root) {
                root = root.cause!!
            }
            return ofFrames(root.javaClass.name, root.stackTrace.map { Frame(it.className, it.methodName) })
        }

        /**
         * Same as [of] for a stack trace that only exists as [Throwable.printStackTrace] output. A text without
         * `at` frames isn't a printed throwable and is grouped by [message] instead.
         */
        fun ofStackTrace(message: String, stackTrace: String): ErrorFingerprint {
            val lines = stackTrace.lines()
            val headers = lines.indices.filter { index ->
                index == 0 || lines[index].startsWith(CAUSED_BY)
            }

            var frames = emptyList<Frame>()
            headers.forEachIndexed { block, start ->
                val end = headers.getOrElse(block + 1) { lines.size }
                val blockLines = lines.subList(start + 1, end)
                val ownFrames = blockLines.filter { it.startsWith(FRAME) }.mapNotNull(::parseFrame)
                val omitted = blockLines.firstNotNullOfOrNull { omittedFrames.matchEntire(it) }?.groupValues?.get(1)?.toInt() ?: 0
                frames = ownFrames + frames.takeLast(omitted)
            }
            if (frames.isEmpty()) return ofMessage(message)

            val header = lines[headers.last()].removePrefix(CAUSED_BY)
            return ofFrames(header.substringBefore(':').trim(), frames)
        }

        private fun ofMessage(message: String): ErrorFingerprint {
            val normalized = message.replace(digits, "#")
            return ErrorFingerprint("message:$normalized", null, normalized.ifBlank { "Empty message" }.take(255), null)
        }

        private fun ofFrames(exceptionClass: String, frames: List<Frame>): ErrorFingerprint {
            val steamwarFrames = frames.filter { it.className.startsWith("de.steamwar.") }
            val significant = steamwarFrames.ifEmpty { frames }.take(SIGNIFICANT_FRAMES)
            val signature = exceptionClass + significant.joinToString("") {
                "\n${it.className}.${it.methodName}".replace(digits, "#")
            }

            val simpleName = exceptionClass.substringAfterLast('.')
            val location = significant.firstOrNull()
            val title = if (location == null) simpleName else "$simpleName in ${location.className.substringAfterLast('.')}.${location.methodName}"
            val module = steamwarFrames.firstOrNull()?.className?.split('.')?.getOrNull(2)?.take(64)
            return ErrorFingerprint(signature, exceptionClass.take(255), title.take(255), module)
        }

        /**
         * Parses `\tat [loader/][module@version/]package.Class.method(File.java:1)`.
         */
        private fun parseFrame(line: String): Frame? {
            val qualifiedMethod = line.removePrefix(FRAME).substringBefore('(').substringAfterLast('/')
            val className = qualifiedMethod.substringBeforeLast('.', "")
            if (className.isEmpty()) return null

            return Frame(className, qualifiedMethod.substringAfterLast('.'))
        }
    }
}
