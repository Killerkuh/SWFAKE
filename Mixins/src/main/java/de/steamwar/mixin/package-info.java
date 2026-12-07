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

/**
 * SteamWar's mixins: patches of Minecraft/Paper classes, applied by the agent (Mixins.jar) while the class
 * loads. They also replace access wideners: {@link de.steamwar.mixin.Accessible} and {@link de.steamwar.mixin.Mutable}
 * on {@link de.steamwar.mixin.Shadow}ed members.
 * <p>
 * Every module using the {@code mixins} Gradle plugin has a mixin source set in {@code mixinsrc/}:
 * <ol>
 *     <li>{@code compileMixinJava} compiles the mixins against the library jars.</li>
 *     <li>{@code mixinJars} applies them to the library jars ({@link de.steamwar.MixinTool}) and writes the
 *     index {@code steamwar-mixins/<module>.list}. Errors in a mixin fail the build here.</li>
 *     <li>The main code compiles against the mixed jars, so it can use constructors, fields and methods the mixins
 *     add.</li>
 *     <li>The plugin jar carries the mixin classes and the index. At server start the agent reads the index of every
 *     plugin jar ({@link de.steamwar.MixinLoader}) and applies the same mixins
 *     ({@link de.steamwar.mixin.applier.MixinApplier}). A failing mixin halts the server.</li>
 * </ol>
 * In the mixed jars every changed member carries {@link de.steamwar.mixin.Patched}, so the IDE shows which mixin
 * changed it.
 * <pre>{@code
 * @Mixin(ClientboundAnimatePacket.class)
 * public abstract class ClientboundAnimatePacketMixin {
 *     @Shadow private int id;
 *
 *     // Plugin code sets this, mixin code calls it: mixin code cannot reference plugin classes
 *     @Add
 *     public static IntUnaryOperator steamwar$idMapper;
 *
 *     @Add
 *     public ClientboundAnimatePacketMixin() {
 *         super();
 *     }
 *
 *     @Surround(since = "f8376852")
 *     public int getId() {
 *         IntUnaryOperator mapper = steamwar$idMapper;
 *         return mapper == null ? original() : mapper.applyAsInt(original());
 *     }
 *
 *     @Original("getId")
 *     private native int original();
 * }
 * }</pre>
 * Rules:
 * <ul>
 *     <li>Mixin code may only reference JDK, Minecraft, Bukkit and Paper classes and
 *     {@link de.steamwar.mixin.ServerType}s. Other plugin classes (including helper, inner and anonymous classes of
 *     the mixin source set) are invisible to the server class loader. Lambdas are fine.</li>
 *     <li>{@link de.steamwar.mixin.ServerType}s of the mixin source set (classes, interfaces, records, ...) are added
 *     to the server class loader, mixins and plugin code share them, e.g. as listener interfaces for hooks.</li>
 *     <li>Every member needs an annotation, added members {@link de.steamwar.mixin.Add}. A name clash with the
 *     target fails.</li>
 *     <li>{@link de.steamwar.mixin.Overwrite}, {@link de.steamwar.mixin.Surround} and
 *     {@link de.steamwar.mixin.ModifyConstant} need the fingerprint of their target method in {@code since}. A new
 *     mixin fails its first build, which prints the value to paste. After that the build fails whenever the target
 *     method changes (e.g. with a Paper update), so the mixin gets reviewed. The agent checks the fingerprints
 *     again on the server and stops it if they differ: the server runs another jar than the build compiled
 *     against.</li>
 *     <li>Added instance fields are initialized in an {@link de.steamwar.mixin.Initializer}, not with a field
 *     initializer. Static field initializers and static blocks are fine.</li>
 *     <li>Mixins touching constructors or calling {@code super.foo()} have to extend the superclass of the target.</li>
 *     <li>Small changes inside a method do not need an overwrite: {@link de.steamwar.mixin.ModifyConstant} replaces
 *     constants, {@link de.steamwar.mixin.Redirect} method calls and field accesses. Both can target all or some
 *     occurrences ({@code ordinal}) and repeat for several methods. Redirect handlers are static, a last
 *     {@link de.steamwar.mixin.Self} parameter gets the target instance.</li>
 *     <li>{@link de.steamwar.mixin.Extendable} removes {@code final} from a class or shadowed method,
 *     {@link de.steamwar.mixin.Priority} orders the mixins of one target.</li>
 *     <li>{@link de.steamwar.mixin.Mutable} on a shadowed field removes its {@code final}. A mixin can have several
 *     targets, and interfaces it implements are added to the target.</li>
 *     <li>Mixins into plugin classes (e.g. FAWE) run in the class loader of that plugin and may also reference its
 *     classes. If the plugin can run in another version than the build compiled against, mark the mixin
 *     {@link de.steamwar.mixin.Mixin#optional()}: the agent then skips it with a warning instead of halting.</li>
 *     <li>Prefix added members with {@code steamwar$} to stay clear of future Minecraft members.</li>
 *     <li>A static field holding a plugin lambda keeps the plugin loaded, reset it in {@code onDisable}.</li>
 * </ul>
 */
package de.steamwar.mixin;
