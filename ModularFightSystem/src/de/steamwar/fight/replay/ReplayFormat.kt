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

package de.steamwar.fight.replay

import de.steamwar.gamecore.message.LocalizedMessage
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * The packets of a replay. A replay is a stream of packets: a byte with the id, then the fields of the packet. Old
 * replays stay playable, never change a packet, add a new one instead.
 *
 * Messages are a key followed by its parameters, each with a type byte (see [MessageCodec]).
 */
object ReplayPacket {
    /** int entity id, int user id */
    const val PLAYER_JOINS = 0x00

    /** int entity id, double x, y, z, float pitch, yaw, byte head yaw */
    const val ENTITY_MOVES = 0x01

    /** int entity id */
    const val ENTITY_DESPAWNS = 0x02

    /** int entity id, boolean sneaks */
    const val PLAYER_SNEAK = 0x03

    /** int entity id, byte animation */
    const val ENTITY_ANIMATION = 0x04

    /** int entity id */
    const val TNT_SPAWN = 0x05

    /** int entity id, double dx, dy, dz */
    const val ENTITY_SPEED = 0x06

    /** int entity id, String item, boolean enchanted, String slot */
    const val PLAYER_ITEM = 0x07

    /** int entity id */
    const val ARROW_SPAWN = 0x08

    /** int entity id */
    const val FIREBALL_SPAWN = 0x09

    /** int entity id, boolean start, boolean off hand */
    const val BOW_SPAN = 0x0a

    /** int entity id */
    const val PLAYER_DAMAGE = 0x0b

    /** int entity id, boolean permanent */
    const val SET_ON_FIRE = 0x0c

    /** Deprecated: boolean blue at negative z, byte arena y, int arena min x, int arena min z */
    const val ARENA_INFO_OLD = 0x20

    /** boolean blue at negative z, int arena min x, int blue paste min y, int arena min z */
    const val ARENA_INFO = 0x21

    /** Deprecated: int x, byte y, int z, int block state */
    const val BLOCK_OLD = 0x30

    /** double x, y, z, String particle */
    const val PARTICLE = 0x31

    /** int x, y, z, String sound, String category, float volume, pitch */
    const val SOUND = 0x32

    /** Deprecated: byte x, y, z relative to the arena, short block state */
    const val SHORT_BLOCK_OLD = 0x33

    /** String sound, float volume, pitch */
    const val SOUND_AT_PLAYER = 0x34

    /** byte x, y, z relative to arena min x, blue paste min y, arena min z, short block state */
    const val SHORT_BLOCK = 0x35

    /** int x, short y, int z, int block state */
    const val BLOCK = 0x36

    /** Deprecated: String message */
    const val CHAT_OLD = 0xa0

    /** Deprecated: String message */
    const val ACTION_BAR_OLD = 0xa1

    /** Deprecated: String message */
    const val SYSTEM_OLD = 0xa2

    /** String key, int display time, Message appendix */
    const val COUNTDOWN = 0xa3

    /** Message */
    const val CHAT = 0xa4

    /** Message */
    const val SYSTEM = 0xa5

    /** int schematic id */
    const val BLUE_SCHEMATIC = 0xb0

    /** int schematic id */
    const val RED_SCHEMATIC = 0xb1

    /** int blue team id, int red team id */
    const val TEAM_IDS = 0xb2

    /** int schematic id, gzipped NBT of the schematic until its end */
    const val BLUE_EMBEDDED_SCHEMATIC = 0xb3

    /** int schematic id, gzipped NBT of the schematic until its end */
    const val RED_EMBEDDED_SCHEMATIC = 0xb4

    /** boolean rotation changed */
    const val BLUE_ROTATION = 0xb5

    /** boolean rotation changed */
    const val RED_ROTATION = 0xb6

    /** Deprecated: String title */
    const val SCOREBOARD_TITLE_OLD = 0xc0

    /** Deprecated: String key, int value */
    const val SCOREBOARD_DATA_OLD = 0xc1

    /** Deprecated: double, double, String, String */
    const val BOSS_BAR_OLD = 0xc2

    /** Deprecated: String subtitle */
    const val SUBTITLE_OLD = 0xc3

    /** Deprecated: String title, subtitle */
    const val WIN_OLD = 0xc4

    /** Message */
    const val SUBTITLE = 0xc5

    /** byte team (0 none, 1 blue, 2 red), Message subtitle */
    const val WIN = 0xc6

    /** double left blue progress, left red progress, Message left blue text, left red text */
    const val BOSS_BAR = 0xc7

    /** String comment */
    const val COMMENT = 0xfe

    const val TICK = 0xff
}

/**
 * Writes and reads [LocalizedMessage]s: the key, then each parameter with its type, then a 0 byte.
 */
object MessageCodec {

    private const val END = 0x00
    private const val BOOLEAN = 0x01
    private const val BYTE = 0x02
    private const val SHORT = 0x03
    private const val INT = 0x04
    private const val FLOAT = 0x05
    private const val DOUBLE = 0x06
    private const val STRING = 0x07
    private const val MESSAGE = 0x08

    fun write(stream: DataOutputStream, message: LocalizedMessage) {
        stream.writeUTF(message.key)
        message.params.forEach { param ->
            when (param) {
                is Boolean -> stream.writeByte(BOOLEAN).also { stream.writeBoolean(param) }
                is Byte -> stream.writeByte(BYTE).also { stream.writeByte(param.toInt()) }
                is Short -> stream.writeByte(SHORT).also { stream.writeShort(param.toInt()) }
                is Int -> stream.writeByte(INT).also { stream.writeInt(param) }
                is Float -> stream.writeByte(FLOAT).also { stream.writeFloat(param) }
                is Double -> stream.writeByte(DOUBLE).also { stream.writeDouble(param) }
                is String -> stream.writeByte(STRING).also { stream.writeUTF(param) }
                is LocalizedMessage -> stream.writeByte(MESSAGE).also { write(stream, param) }
                // Anything else, like chat colors, is shown as text
                else -> stream.writeByte(STRING).also { stream.writeUTF(param.toString()) }
            }
        }
        stream.writeByte(END)
    }

    fun read(stream: DataInputStream): LocalizedMessage {
        val key = stream.readUTF()
        val params = mutableListOf<Any>()
        while (true) {
            params += when (val type = stream.readUnsignedByte()) {
                END -> break
                BOOLEAN -> stream.readBoolean()
                BYTE -> stream.readByte()
                SHORT -> stream.readShort()
                INT -> stream.readInt()
                FLOAT -> stream.readFloat()
                DOUBLE -> stream.readDouble()
                STRING -> stream.readUTF()
                MESSAGE -> read(stream)
                else -> throw IllegalStateException("Unknown message parameter type $type")
            }
        }
        return LocalizedMessage(key, *params.toTypedArray())
    }
}
