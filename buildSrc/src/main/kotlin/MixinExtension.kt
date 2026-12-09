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

import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty

abstract class MixinExtension {

    /**
     * Libraries the mixins of this module patch, as "group:name" of a compile classpath dependency. The main code
     * compiles against the patched copies, so does the code of projects with mixins building on this one.
     */
    abstract val libraries: SetProperty<String>

    /** The Paper server (Minecraft and CraftBukkit) of the paperweight dev bundle, see steamwar.paper */
    fun paperServer() {
        libraries.add(PAPER_SERVER)
    }

    fun fromCatalog(vararg dependencies: Provider<MinimalExternalModuleDependency>) {
        dependencies.forEach { dependency -> libraries.add(dependency.map { "${it.module.group}:${it.module.name}" }) }
    }

    companion object {
        /** Not a module: paperweight adds the server as a file dependency through this configuration */
        const val PAPER_SERVER = "mojangMappedServer"
    }
}
