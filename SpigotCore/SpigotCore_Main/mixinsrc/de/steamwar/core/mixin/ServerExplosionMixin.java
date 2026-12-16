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

package de.steamwar.core.mixin;

import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Redirect;
import de.steamwar.mixin.Self;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.bukkit.craftbukkit.util.CraftVector;
import org.bukkit.util.Vector;

/**
 * Paper only calls {@link EntityKnockbackEvent} for living entities pushed by an explosion. This calls it for all
 * other entities (TNT, falling blocks, items, projectiles, ...) as well, with {@link EntityKnockbackEvent.Cause#EXPLOSION}.
 * If the explosion has a source entity (TNT, creeper, wind charge, ...), it is an
 * {@link EntityPushedByEntityAttackEvent} with that entity as {@link EntityPushedByEntityAttackEvent#getPushedBy()}.
 */
@Mixin(ServerExplosion.class)
public abstract class ServerExplosionMixin {

    @Redirect.Call(method = "hurtEntities", owner = Entity.class, name = "pushFromExplosion", since = "f7702dfc")
    private static void steamwar$push(Entity entity, Vec3 knockback, @Self ServerExplosion explosion) {
        // Paper already called the event for living entities, explosions push lots of TNT: skip it if nobody listens
        if (entity instanceof LivingEntity || EntityKnockbackEvent.getHandlerList().getRegisteredListeners().length == 0) {
            entity.pushFromExplosion(knockback);
            return;
        }

        Entity source = explosion.getDirectSourceEntity();
        Vector vector = CraftVector.toBukkit(knockback);
        EntityKnockbackEvent event = source == null
                ? new EntityKnockbackEvent(entity.getBukkitEntity(), EntityKnockbackEvent.Cause.EXPLOSION, vector)
                : new EntityPushedByEntityAttackEvent(entity.getBukkitEntity(), EntityKnockbackEvent.Cause.EXPLOSION, source.getBukkitEntity(), vector);
        if (event.callEvent()) entity.pushFromExplosion(CraftVector.toVec3(event.getKnockback()));
    }
}
