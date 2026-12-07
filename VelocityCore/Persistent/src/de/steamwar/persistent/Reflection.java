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

package de.steamwar.persistent;


import de.steamwar.result.Result;
import lombok.experimental.UtilityClass;

@UtilityClass
public class Reflection {

    /*
     * Result is shaded relocated into this jar, so it must not appear in the public API:
     * VelocityCore compiles against the unshaded classes and ships its own copy.
     * The factories are used in static initialisers, where there is no caller to decide,
     * so they throw.
     */

    public static class Field<C, T> {
        private final java.lang.reflect.Field f;

        private Field(java.lang.reflect.Field f) {
            this.f = f;
        }

        public static <C, T> Field<C, T> of(Class<C> target, String name) {
            return Result.catching(NoSuchFieldException.class, () -> target.getDeclaredField(name))
                    .onOk(f -> f.setAccessible(true))
                    .map(f -> new Field<C, T>(f))
                    .orElseThrow(e -> new IllegalArgumentException("Cannot find field with name " + name, e));
        }

        public T get(C target) {
            return Result.catching(IllegalAccessException.class, () -> (T) f.get(target))
                    .orElseThrow(e -> new IllegalArgumentException("Cannot access reflection.", e));
        }

        public void set(C target, T value) {
            Result.catchingVoid(IllegalAccessException.class, () -> f.set(target, value))
                    .orElseThrow(e -> new IllegalArgumentException("Cannot access reflection.", e));
        }
    }

    public static class Method<C> {
        private final java.lang.reflect.Method m;

        private Method(java.lang.reflect.Method m) {
            this.m = m;
        }

        public static <C> Method<C> of(Class<C> clazz, String methodName, Class<?>... params) {
            return Result.catching(NoSuchMethodException.class, () -> clazz.getDeclaredMethod(methodName, params))
                    .onOk(m -> m.setAccessible(true))
                    .map(m -> new Method<C>(m))
                    .orElseThrow(e -> new IllegalArgumentException("Cannot find method with name " + methodName, e));
        }

        public Object invoke(C target, Object... arguments) {
            return Result.catching(Exception.class, () -> m.invoke(target, arguments))
                    .orElseThrow(e -> new IllegalArgumentException("Cannot invoke method " + m, e));
        }
    }
}
