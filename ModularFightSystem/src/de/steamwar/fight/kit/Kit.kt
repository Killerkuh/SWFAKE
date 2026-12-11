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

package de.steamwar.fight.kit

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import java.io.File

/**
 * The items a fighter gets when the fight starts.
 *
 * @param enterStage index of the boarding stage of the game mode, from which time on the kit may board
 * @param tnt the kit may place TNT
 */
class Kit(
    val name: String,
    private val inventory: List<ItemStack?>,
    private val armor: List<ItemStack?>,
    private val effects: List<PotionEffect>,
    val enterStage: Int,
    val tnt: Boolean,
    private val leaderAllowed: Boolean,
    private val memberAllowed: Boolean,
) {

    fun usableBy(leader: Boolean) = if (leader) leaderAllowed else memberAllowed

    val leaderExclusive: Boolean
        get() = !memberAllowed

    val items: List<ItemStack?>
        get() = inventory

    val armorItems: List<ItemStack?>
        get() = armor

    fun give(player: Player) {
        player.inventory.clear()
        player.inventory.setContents(inventory.map { it?.clone() }.toTypedArray())
        player.inventory.setArmorContents(armor.map { it?.clone() }.toTypedArray())
        player.addPotionEffects(effects)
    }

    /**
     * The kit has an item like the stack, with the same enchantments.
     */
    operator fun contains(stack: ItemStack) = (inventory + armor).any { it != null && similar(it, stack) }

    private fun similar(stack: ItemStack, other: ItemStack): Boolean {
        if (stack.type != other.type) return false
        if (stack.hasItemMeta() != other.hasItemMeta()) return false
        return stack.enchantments == other.enchantments
    }

    companion object {
        fun fromConfig(section: ConfigurationSection): Kit {
            @Suppress("UNCHECKED_CAST")
            return Kit(
                section.name,
                section.getList("Items").orEmpty().map { it as ItemStack? },
                if (section.isList("Armor")) section.getList("Armor").orEmpty().map { it as ItemStack? } else listOf(null, null, null, null),
                if (section.isList("Effects")) section.getList("Effects").orEmpty().filterIsInstance<PotionEffect>() else emptyList(),
                section.getInt("EnterStage", 0),
                section.getBoolean("TNT", true),
                section.getBoolean("LeaderAllowed"),
                section.getBoolean("MemberAllowed"),
            )
        }
    }
}

/**
 * The kits of the game mode, from the kit file in the plugin folder.
 */
class KitRepository(file: File) {

    val kits: List<Kit>

    init {
        require(file.exists()) { "The kit file ${file.absolutePath} is missing" }
        val section = YamlConfiguration.loadConfiguration(file).getConfigurationSection("Kits") ?: error("${file.name} has no Kits")
        kits = section.getKeys(false).map { Kit.fromConfig(section.getConfigurationSection(it)!!) }
    }

    fun byName(name: String): Kit? = kits.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun available(leader: Boolean) = kits.filter { it.usableBy(leader) }
}
