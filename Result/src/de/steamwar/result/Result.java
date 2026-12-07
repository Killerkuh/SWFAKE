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

package de.steamwar.result;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The outcome of an operation that can fail in an expected way: either {@link Ok} with a value
 * or {@link Err} with an error.
 *
 * <p>Expected failures (empty clipboard, unparsable input, missing file) are values of {@code E},
 * ideally a sealed interface of records, so callers handle every case with an exhaustive switch:
 *
 * <pre>{@code
 * switch (SchematicData.saveFromPlayer(player, node)) {
 *     case Result.Ok(var ignored) -> download(player, node);
 *     case Result.Err(SaveError.NoClipboard()) -> MESSAGE.send("CLIPBOARD_EMPTY", player);
 *     case Result.Err(SaveError.Failed(var cause)) -> throw new SecurityException(cause);
 * }
 * }</pre>
 *
 * <p>Bugs (null where none is allowed, broken invariants) stay exceptions. The {@code catching}
 * adapters are the only place a {@code try} is needed; they turn exceptions from APIs we do not
 * own into a {@code Result} and let every other exception through unchanged.
 */
public sealed interface Result<T, E> permits Result.Ok, Result.Err {

    record Ok<T, E>(T value) implements Result<T, E> {
        /** An {@code Ok} holds no {@code E}, so it is valid for any error type. */
        @SuppressWarnings("unchecked")
        <F> Result<T, F> retype() {
            return (Result<T, F>) this;
        }
    }

    record Err<T, E>(E error) implements Result<T, E> {
        public Err {
            Objects.requireNonNull(error, "error");
        }

        /** An {@code Err} holds no {@code T}, so it is valid for any value type. */
        @SuppressWarnings("unchecked")
        <U> Result<U, E> retype() {
            return (Result<U, E>) this;
        }
    }

    @FunctionalInterface
    interface ThrowingSupplier<T> {
        T get() throws Throwable;
    }

    @FunctionalInterface
    interface ThrowingFunction<A, B> {
        B apply(A a) throws Throwable;
    }

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws Throwable;
    }

    static <T, E> Result<T, E> ok(T value) {
        return new Ok<>(value);
    }

    static <E> Result<Void, E> ok() {
        return new Ok<>(null);
    }

    static <T, E> Result<T, E> err(E error) {
        return new Err<>(error);
    }

    /**
     * Runs {@code body}; an exception of {@code type} becomes an {@link Err}, any other exception
     * propagates as if this call were not there.
     */
    static <T, X extends Throwable> Result<T, X> catching(Class<X> type, ThrowingSupplier<? extends T> body) {
        try {
            return ok(body.get());
        } catch (Throwable e) {
            return err(onlyCatch(type, e));
        }
    }

    /** {@link #catching(Class, ThrowingSupplier)} for a body without a value. */
    static <X extends Throwable> Result<Void, X> catchingVoid(Class<X> type, ThrowingRunnable body) {
        try {
            body.run();
            return ok();
        } catch (Throwable e) {
            return err(onlyCatch(type, e));
        }
    }

    /** Like a multi-catch: exceptions of either type become an {@link Err}, typed as their common supertype. */
    static <T, X extends Throwable> Result<T, X> catching(Class<? extends X> first, Class<? extends X> second, ThrowingSupplier<? extends T> body) {
        return catchingAll(List.of(first, second), body);
    }

    static <T, X extends Throwable> Result<T, X> catching(Class<? extends X> first, Class<? extends X> second, Class<? extends X> third, ThrowingSupplier<? extends T> body) {
        return catchingAll(List.of(first, second, third), body);
    }

    static <X extends Throwable> Result<Void, X> catchingVoid(Class<? extends X> first, Class<? extends X> second, ThrowingRunnable body) {
        return catchingAll(List.of(first, second), () -> {
            body.run();
            return null;
        });
    }

    /** {@link #catching(Class, ThrowingSupplier)} with a resource that is closed afterwards, like try-with-resources. */
    static <R extends AutoCloseable, T, X extends Throwable> Result<T, X> using(Class<X> type, ThrowingSupplier<? extends R> open, ThrowingFunction<? super R, ? extends T> body) {
        return catching(type, () -> {
            try (R resource = open.get()) {
                return body.apply(resource);
            }
        });
    }

    default boolean isOk() {
        return this instanceof Ok;
    }

    default boolean isErr() {
        return this instanceof Err;
    }

    /** The value, or empty if this is an error or the value is {@code null}. */
    default Optional<T> toOptional() {
        return this instanceof Ok<T, E>(T value) ? Optional.ofNullable(value) : Optional.empty();
    }

    default Optional<E> errOptional() {
        return this instanceof Err<T, E>(E error) ? Optional.of(error) : Optional.empty();
    }

    default <U> Result<U, E> map(Function<? super T, ? extends U> mapper) {
        return switch (this) {
            case Ok<T, E>(T value) -> ok(mapper.apply(value));
            case Err<T, E> err -> err.retype();
        };
    }

    default <F> Result<T, F> mapErr(Function<? super E, ? extends F> mapper) {
        return switch (this) {
            case Ok<T, E> ok -> ok.retype();
            case Err<T, E>(E error) -> err(mapper.apply(error));
        };
    }

    /** Chains a second fallible step that only runs if this one succeeded. */
    default <U> Result<U, E> flatMap(Function<? super T, ? extends Result<U, E>> next) {
        return switch (this) {
            case Ok<T, E>(T value) -> next.apply(value);
            case Err<T, E> err -> err.retype();
        };
    }

    /** Drops the value, for callers that only care whether it worked. */
    default Result<Void, E> asVoid() {
        return map(value -> null);
    }

    /** Tries {@code alternative} if this is an error; an {@code Ok} is kept. */
    default <F> Result<T, F> recover(Function<? super E, ? extends Result<T, F>> alternative) {
        return switch (this) {
            case Ok<T, E> ok -> ok.retype();
            case Err<T, E>(E error) -> alternative.apply(error);
        };
    }

    default <R> R fold(Function<? super T, ? extends R> onOk, Function<? super E, ? extends R> onErr) {
        return switch (this) {
            case Ok<T, E>(T value) -> onOk.apply(value);
            case Err<T, E>(E error) -> onErr.apply(error);
        };
    }

    default Result<T, E> onOk(Consumer<? super T> action) {
        if (this instanceof Ok<T, E>(T value)) action.accept(value);
        return this;
    }

    default Result<T, E> onErr(Consumer<? super E> action) {
        if (this instanceof Err<T, E>(E error)) action.accept(error);
        return this;
    }

    default T orElse(T fallback) {
        return this instanceof Ok<T, E>(T value) ? value : fallback;
    }

    default T orElseGet(Function<? super E, ? extends T> fallback) {
        return fold(Function.identity(), fallback);
    }

    /** The value; an error becomes the exception built by {@code toException}. */
    default <X extends Throwable> T orElseThrow(Function<? super E, ? extends X> toException) throws X {
        return switch (this) {
            case Ok<T, E>(T value) -> value;
            case Err<T, E>(E error) -> throw toException.apply(error);
        };
    }

    /**
     * The value; an error becomes an {@link IllegalStateException}, with the error as cause if it
     * is a {@link Throwable}. For call sites that consider the error a bug.
     */
    default T orElseThrow() {
        return orElseThrow(error -> error instanceof Throwable cause
                ? new IllegalStateException(cause.getMessage(), cause)
                : new IllegalStateException(String.valueOf(error)));
    }

    /**
     * Throws {@code e} unchanged, checked or not. For the last arm of a switch over a broad
     * {@code catching(Throwable.class, ...)}, so the errors no arm handles propagate as before:
     * {@code case Result.Err(var e) -> throw Result.rethrow(e);}
     */
    static RuntimeException rethrow(Throwable e) {
        throw Result.<RuntimeException>sneakyThrow(e);
    }

    @SuppressWarnings("unchecked")
    private static <T, X extends Throwable> Result<T, X> catchingAll(List<Class<? extends X>> types, ThrowingSupplier<? extends T> body) {
        try {
            return ok(body.get());
        } catch (Throwable e) {
            if (types.stream().noneMatch(type -> type.isInstance(e))) throw rethrow(e);
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return err((X) e);
        }
    }

    private static <X extends Throwable> X onlyCatch(Class<X> type, Throwable e) {
        if (!type.isInstance(e)) throw rethrow(e);
        if (e instanceof InterruptedException) Thread.currentThread().interrupt();
        return type.cast(e);
    }

    @SuppressWarnings("unchecked")
    private static <X extends Throwable> RuntimeException sneakyThrow(Throwable t) throws X {
        throw (X) t;
    }
}
