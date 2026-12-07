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

package de.steamwar.linkage;

import de.steamwar.linkage.api.Disable;
import de.steamwar.linkage.api.Enable;
import de.steamwar.result.Result;
import lombok.NonNull;
import lombok.SneakyThrows;
import lombok.experimental.StandardException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public abstract class AbstractLinker<T> {

    protected final T plugin;
    private Map<Class<?>, Object> instances = new HashMap<>();
    private final List<Object> fieldInstances = new ArrayList<>();

    protected AbstractLinker(@NonNull T plugin) {
        this.plugin = plugin;
        instances.put(plugin.getClass(), plugin);
    }

    @StandardException
    public static class LinkException extends Exception {
    }

    /** Creates, links and enables every {@link Linked} class; the caller decides what a failure means. */
    public final Result<Void, LinkException> link() {
        return Result.catchingVoid(LinkException.class, this::linkOrThrow);
    }

    private void linkOrThrow() throws LinkException {
        List<Class<?>> classes = new ArrayList<>();
        BufferedReader index = new BufferedReader(new InputStreamReader(plugin.getClass().getResourceAsStream("/META-INF/annotations/de.steamwar.linkage.Linked")));
        for (String name : (Iterable<String>) index.lines()::iterator) {
            switch (Result.catching(Throwable.class, () -> Class.forName(name, false, plugin.getClass().getClassLoader()))) {
                case Result.Ok(var clazz) -> classes.add(clazz);
                case Result.Err(NoClassDefFoundError e) -> {
                    // Depends on a plugin that is not installed
                }
                case Result.Err(ClassNotFoundException e) -> throw new LinkException(e.getMessage(), e);
                case Result.Err(var e) -> throw Result.rethrow(e);
            }
        }

        for (Class<?> clazz : classes) {
            if (!eventModeCheck(clazz, clazz.getAnnotation(EventMode.class))) continue;
            if (!Arrays.stream(clazz.getAnnotationsByType(PluginCheck.class)).allMatch(pluginCheck -> pluginCheck(clazz, pluginCheck))) continue;

            Object any = Result.catching(ReflectiveOperationException.class, clazz::newInstance)
                    .orElseThrow(e -> new LinkException(e.getMessage(), e));
            instances.put(clazz, any);

            Result.catchingVoid(SecurityException.class, () -> {
                if (any instanceof Enable) {
                    ((Enable) any).enable();
                }
                linkObject(any);
                linkFields(any);
            }).orElseThrow(AbstractLinker::toLinkException);
        }

        for (Map.Entry<Class<?>, Object> entry : instances.entrySet()) {
            for (Field field : entry.getKey().getDeclaredFields()) {
                if (field.getAnnotation(LinkedInstance.class) == null) continue;
                Result.catchingVoid(IllegalAccessException.class, () -> {
                    field.setAccessible(true);
                    field.set(Modifier.isStatic(field.getModifiers()) ? null : entry.getValue(), instances.get(field.getType()));
                }).orElseThrow(e -> new LinkException(e.getMessage(), e));
            }
        }

        // After the injection, as timers may run immediately on another thread
        for (Object any : instances.values()) {
            scheduleTimers(any);
        }
        for (Object any : fieldInstances) {
            scheduleTimers(any);
        }
    }

    private void scheduleTimers(Object any) throws LinkException {
        for (Method method : any.getClass().getDeclaredMethods()) {
            LinkedTimer timer = method.getAnnotation(LinkedTimer.class);
            if (timer == null) continue;

            String name = any.getClass().getName() + "." + method.getName();
            if (method.getParameterCount() != 0) {
                throw new LinkException("Linked timer " + name + " must not have parameters");
            }

            MethodHandle handle = Result.catching(IllegalAccessException.class, () -> MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup()).unreflect(method))
                    .orElseThrow(e -> new LinkException("Could not access linked timer " + name, e));
            if (!Modifier.isStatic(method.getModifiers())) {
                handle = handle.bindTo(any);
            }
            // Discards the return value
            MethodHandle timerHandle = handle.asType(MethodType.methodType(void.class));

            scheduleTimer(() -> runTimer(timerHandle), timer.delay(), timer.period(), timer.unit());
        }
    }

    @SneakyThrows
    private static void runTimer(MethodHandle timer) {
        timer.invokeExact();
    }

    private void linkFields(Object any) {
        for (Field field : any.getClass().getDeclaredFields()) {
            if (field.getAnnotation(Linked.class) == null) continue;

            Object value = Result.catching(IllegalAccessException.class, () -> {
                field.setAccessible(true);
                return field.get(Modifier.isStatic(field.getModifiers()) ? null : any);
            }).orElseThrow(e -> new SecurityException(e.getMessage(), e));

            if (value == null) {
                String message = "Linked field " + any.getClass().getName() + "." + field.getName() + " is not initialised";
                throw new SecurityException(message, new IllegalStateException(message));
            }

            fieldInstances.add(value);
            if (value instanceof Enable) {
                ((Enable) value).enable();
            }
            linkObject(value);
        }
    }

    /** Linked code reports failures as a {@link SecurityException} whose cause is the real error. */
    private static LinkException toLinkException(SecurityException e) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        return new LinkException(cause.getMessage(), cause);
    }

    public final void unlink() {
        instances.forEach((aClass, any) -> {
            unlinkObject(any);
            if (any instanceof Disable) {
                ((Disable) any).disable();
            }
        });
        fieldInstances.forEach(any -> {
            unlinkObject(any);
            if (any instanceof Disable) {
                ((Disable) any).disable();
            }
        });
    }

    public final void addLinkableInstance(@NonNull Object instance) {
        instances.put(instance.getClass(), instance);
    }

    /**
     * @return {@code true} if the clazz passes the checks {@code false} otherwise
     */
    protected boolean pluginCheck(@NonNull Class<?> clazz, PluginCheck pluginCheck) {
        return true;
    }

    /**
     * @return {@code true} if the clazz passes the checks {@code false} otherwise
     */
    protected boolean eventModeCheck(@NonNull Class<?> clazz, EventMode eventMode) {
        return true;
    }

    /**
     * There is no need in calling {@link Enable#enable()} by this method.
     */
    protected void linkObject(Object any) {
    }

    /**
     * Runs the runnable repeatedly for a {@link LinkedTimer}.
     *
     * @param delay  time until the first run, in unit
     * @param period time between two runs, in unit
     */
    protected abstract void scheduleTimer(Runnable runnable, long delay, long period, LinkedTimer.Unit unit);

    /**
     * There is no need in calling {@link Disable#disable()} ()} by this method.
     */
    protected void unlinkObject(Object any) {
    }
}
