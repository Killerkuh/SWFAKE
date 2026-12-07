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

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.*;

public class ResultTest {

    sealed interface LoginError {
        record Banned(String reason) implements LoginError {
        }

        record UnknownUser() implements LoginError {
        }
    }

    private static Result<String, LoginError> login(String name) {
        return switch (name) {
            case "jojo" -> Result.ok("welcome");
            case "griefer" -> Result.err(new LoginError.Banned("griefing"));
            default -> Result.err(new LoginError.UnknownUser());
        };
    }

    private static String describe(Result<String, LoginError> result) {
        return switch (result) {
            case Result.Ok(var greeting) -> greeting;
            case Result.Err(LoginError.Banned(var reason)) -> "banned: " + reason;
            case Result.Err(LoginError.UnknownUser()) -> "who?";
        };
    }

    @Test
    public void exhaustiveSwitchOverNestedErrors() {
        assertEquals("welcome", describe(login("jojo")));
        assertEquals("banned: griefing", describe(login("griefer")));
        assertEquals("who?", describe(login("nobody")));
    }

    @Test
    public void catchingTurnsTheNamedExceptionIntoErr() {
        Result<Integer, NumberFormatException> result = Parse.integer("abc");
        assertTrue(result.isErr());
        assertEquals(Optional.empty(), result.toOptional());
        assertEquals(42, (int) Parse.integer("42").orElse(-1));
    }

    @Test
    public void catchingLetsOtherExceptionsThrough() {
        IllegalStateException bug = new IllegalStateException("bug");
        try {
            Result.catching(IOException.class, () -> {
                throw bug;
            });
            fail("expected the IllegalStateException to propagate");
        } catch (IllegalStateException e) {
            assertSame(bug, e);
        }
    }

    @Test
    public void catchingLetsOtherCheckedExceptionsThrough() {
        // Rethrown unchecked: javac does not know catching() can throw it, hence catch (Exception).
        Exception checked = new java.util.concurrent.TimeoutException();
        try {
            Result.catching(IOException.class, () -> {
                throw checked;
            });
            fail("expected the TimeoutException to propagate");
        } catch (Exception e) {
            assertSame(checked, e);
        }
    }

    @Test
    public void flatMapStopsAtTheFirstError() {
        List<String> steps = new ArrayList<>();
        Result<Integer, NumberFormatException> result = Parse.integer("x")
                .onOk(v -> steps.add("parsed"))
                .flatMap(v -> {
                    steps.add("second step");
                    return Result.ok(v * 2);
                });
        assertTrue(result.isErr());
        assertTrue(steps.isEmpty());

        assertEquals(42, (int) Parse.integer("21").flatMap(v -> Result.<Integer, NumberFormatException>ok(v * 2)).orElseThrow());
    }

    @Test
    public void usingClosesTheResource() {
        boolean[] closed = {false};
        Result<String, IOException> result = Result.using(IOException.class, () -> () -> closed[0] = true, resource -> "read");
        assertEquals("read", result.orElseThrow());
        assertTrue(closed[0]);
    }

    @Test(expected = IllegalStateException.class)
    public void orElseThrowWrapsTheError() {
        Parse.integer("nope").orElseThrow();
    }

    @Test
    public void mapErrAndFold() {
        String message = Parse.enumConstant(Thread.State.class, "sleeping")
                .mapErr(Throwable::getMessage)
                .fold(state -> "state " + state, error -> error);
        assertEquals("No State named sleeping", message);
        assertEquals(Thread.State.RUNNABLE, Parse.enumConstant(Thread.State.class, "runnable").orElseThrow());
    }
}
