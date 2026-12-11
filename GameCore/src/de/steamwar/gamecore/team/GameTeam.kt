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

package de.steamwar.gamecore.team

import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.DyeColor
import org.bukkit.entity.Entity
import org.bukkit.scoreboard.Team
import java.util.UUID

/**
 * A member of a [GameTeam], identified by the UUID of its entity.
 */
interface TeamMember {
    val uuid: UUID
}

/**
 * Members, leader and ready state of a team, and the scoreboard team that colors the name tags of its members.
 *
 * @param key name of the scoreboard team, unique on the server
 * @param joinScoreboardTeam false keeps the members out of the scoreboard team, for games whose name tags, name colors
 * and friendly fire do not depend on the team
 */
open class GameTeam<M : TeamMember> @JvmOverloads constructor(val key: String, name: String, colorCode: Char, private val joinScoreboardTeam: Boolean = true) {

    var name: String = name
        private set

    var colorCode: Char = colorCode
        private set

    val color: ChatColor
        get() = ChatColor.getByChar(colorCode) ?: ChatColor.GRAY

    /** The dye of the team color, for colored blocks */
    val dyeColor: DyeColor
        get() = dyeColors[color] ?: DyeColor.LIGHT_GRAY

    val prefix: String
        get() = "§$colorCode"

    val coloredName: String
        get() = prefix + name

    private val membersByUuid = LinkedHashMap<UUID, M>()

    val members: Collection<M>
        get() = membersByUuid.values

    val size: Int
        get() = membersByUuid.size

    var leader: M? = null
        protected set

    val scoreboardTeam: Team = scoreboardTeam(key).apply {
        setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.FOR_OWN_TEAM)
        setAllowFriendlyFire(false)
        @Suppress("DEPRECATION")
        setColor(this@GameTeam.color)
    }

    fun rename(prefix: String, name: String) {
        this.name = name
        colorCode = colorCodeOf(prefix) ?: colorCode
        @Suppress("DEPRECATION")
        scoreboardTeam.color = color
    }

    operator fun contains(entity: Entity) = membersByUuid.containsKey(entity.uniqueId)

    operator fun get(entity: Entity): M? = membersByUuid[entity.uniqueId]

    operator fun get(uuid: UUID): M? = membersByUuid[uuid]

    protected fun putMember(member: M, entryName: String) {
        membersByUuid[member.uuid] = member
        if (joinScoreboardTeam) scoreboardTeam.addEntry(entryName)
    }

    protected fun removeMember(member: M, entryName: String) {
        membersByUuid.remove(member.uuid)
        if (joinScoreboardTeam) scoreboardTeam.removeEntry(entryName)
        if (leader == member) leader = null
    }

    protected fun clearMembers() {
        scoreboardTeam.entries.forEach { scoreboardTeam.removeEntry(it) }
        membersByUuid.clear()
        leader = null
    }

    override fun toString() = name

    companion object {
        /**
         * The last color code of the prefix, formatting codes like bold follow it.
         */
        fun colorCodeOf(prefix: String): Char? =
            ChatColor.getLastColors(prefix).chunked(2).mapNotNull { ChatColor.getByChar(it.last()) }.lastOrNull { it.isColor }?.char

        private val dyeColors = mapOf(
            ChatColor.WHITE to DyeColor.WHITE,
            ChatColor.GOLD to DyeColor.ORANGE,
            ChatColor.LIGHT_PURPLE to DyeColor.MAGENTA,
            ChatColor.BLUE to DyeColor.LIGHT_BLUE,
            ChatColor.YELLOW to DyeColor.YELLOW,
            ChatColor.GREEN to DyeColor.LIME,
            ChatColor.RED to DyeColor.RED,
            ChatColor.DARK_GRAY to DyeColor.GRAY,
            ChatColor.DARK_AQUA to DyeColor.CYAN,
            ChatColor.DARK_PURPLE to DyeColor.PURPLE,
            ChatColor.DARK_BLUE to DyeColor.BLUE,
            ChatColor.AQUA to DyeColor.CYAN,
            ChatColor.DARK_GREEN to DyeColor.GREEN,
            ChatColor.DARK_RED to DyeColor.RED,
            ChatColor.BLACK to DyeColor.BLACK,
            ChatColor.GRAY to DyeColor.LIGHT_GRAY,
        )

        /**
         * The team of the main scoreboard with the name, created if missing.
         */
        fun scoreboardTeam(name: String): Team {
            val scoreboard = Bukkit.getScoreboardManager().mainScoreboard
            return scoreboard.getTeam(name) ?: scoreboard.registerNewTeam(name)
        }
    }
}

/**
 * The two teams of a blue against red game.
 */
class TeamPair<T : GameTeam<*>>(val blue: T, val red: T) : Iterable<T> {

    override fun iterator() = listOf(blue, red).iterator()

    fun opposite(team: T): T = when (team) {
        blue -> red
        red -> blue
        else -> throw IllegalArgumentException("$team is not part of this game")
    }

    fun of(entity: Entity): T? = firstOrNull { entity in it }

    fun side(team: T): TeamSide = if (team == blue) TeamSide.BLUE else TeamSide.RED

    operator fun get(side: TeamSide): T = when (side) {
        TeamSide.BLUE -> blue
        TeamSide.RED -> red
    }
}

enum class TeamSide {
    BLUE,
    RED;
}
