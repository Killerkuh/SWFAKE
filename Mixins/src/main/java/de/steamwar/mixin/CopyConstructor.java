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

package de.steamwar.mixin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Adds a shallow copy constructor to the target. Its body is generated: it copies every instance field of the target,
 * including final fields and fields added by mixins, from the given original. The body written in the mixin is
 * ignored, so the copy never misses a field that Minecraft or Paper add later.
 * <pre>{@code
 * @CopyConstructor
 * public ClientboundLevelChunkPacketDataMixin(ClientboundLevelChunkPacketData original) {
 *     super();
 * }
 * }</pre>
 * The constructor takes exactly one parameter, the target type. Only the target's own fields are copied, so the
 * target has to extend {@code Object}. Initializers ({@link Initializer}) do not run for copies.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.CONSTRUCTOR)
public @interface CopyConstructor {}
