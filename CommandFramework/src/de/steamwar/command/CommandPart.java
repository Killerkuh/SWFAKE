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

package de.steamwar.command;

import de.steamwar.result.Result;
import lombok.Setter;

import java.lang.reflect.Array;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

class CommandPart<T> {

    private static final String[] EMPTY_STRING_ARRAY = new String[0];
    private static final Object[] EMPTY_OBJECT_ARRAY = new Object[0];

    private AbstractSWCommand<T> command;
    private AbstractTypeMapper<T, ?> typeMapper;
    private List<AbstractValidator<T, Object>> validators = new ArrayList<>();
    private Class<?> varArgType;
    private String optional;

    private CommandPart<T> next = null;

    @Setter
    private boolean ignoreAsArgument = false;

    @Setter
    private boolean onlyUseIfNoneIsGiven = false;

    private Parameter parameter;
    private int parameterIndex;

    private CommandPart(AbstractSWCommand<T> command, AbstractTypeMapper<T, ?> typeMapper, Class<?> varArgType, String optional, Parameter parameter, int parameterIndex) {
        this.command = command;
        this.typeMapper = typeMapper;
        this.varArgType = varArgType;
        this.optional = optional;
        this.parameter = parameter;
        this.parameterIndex = parameterIndex;
    }

    /** A fixed word of a subcommand, like {@code add} in {@code /team add <player>}. */
    public static <T> CommandPart<T> literal(AbstractSWCommand<T> command, String value) {
        return new CommandPart<>(command, SWCommandUtils.createMapper(value), null, null, null, -1);
    }

    public static <T> Result<CommandPart<T>, String> argument(AbstractSWCommand<T> command, AbstractTypeMapper<T, ?> typeMapper, Class<?> varArgType, String optional, Parameter parameter, int parameterIndex) {
        if (optional != null && varArgType != null) {
            return Result.err("A vararg part can't have an optional part! Parameter " + parameterIndex);
        }
        return Result.ok(new CommandPart<>(command, typeMapper, varArgType, optional, parameter, parameterIndex));
    }

    void addValidator(AbstractValidator<T, Object> validator) {
        if (validator == null) return;
        validators.add(validator);
    }

    public void setNext(CommandPart<T> next) {
        if (varArgType != null) {
            throw new IllegalArgumentException("There can't be a next part if this is a vararg part! In method " + parameter.getDeclaringExecutable() + " with parameter " + parameterIndex);
        }
        this.next = next;
    }

    public boolean isHelp() {
        if (next == null) {
            if (varArgType == null) {
                return false;
            }
            if (varArgType != String.class) {
                return false;
            }
            return typeMapper == SWCommandUtils.STRING_MAPPER;
        } else {
            return next.isHelp();
        }
    }

    public Result<Void, ArgumentError> generateArgumentArray(Consumer<Runnable> errors, List<Object> current, T sender, String[] args, int startIndex) {
        if (varArgType != null) {
            Object array = Array.newInstance(varArgType, args.length - startIndex);
            for (int i = startIndex; i < args.length; i++) {
                if (!(checkArgument(null, sender, args, current, i) instanceof Result.Ok<Object, ArgumentError>(Object value))) {
                    return Result.err(ArgumentError.UNMAPPABLE);
                }
                Array.set(array, i - startIndex, value);
            }
            for (AbstractValidator<T, Object> validator : validators) {
                if (!validator.validate(sender, array, (s, objects) -> {
                    errors.accept(() -> command.sendMessage(sender, s, objects));
                })) return Result.err(ArgumentError.REJECTED);
            }
            current.add(array);
            return Result.ok();
        }

        return switch (checkArgument(errors, sender, args, current, startIndex)) {
            case Result.Err<Object, ArgumentError>(var error) when optional == null -> Result.err(error);
            case Result.Err<Object, ArgumentError>(var error) -> {
                if (!ignoreAsArgument) {
                    if (onlyUseIfNoneIsGiven && startIndex < args.length) {
                        yield Result.err(error);
                    }
                    current.add(typeMapper.map(sender, new PreviousArguments(EMPTY_STRING_ARRAY, EMPTY_OBJECT_ARRAY), optional));
                }
                yield next != null ? next.generateArgumentArray(errors, current, sender, args, startIndex) : Result.ok();
            }
            case Result.Ok<Object, ArgumentError>(var value) -> {
                if (!ignoreAsArgument) {
                    current.add(value);
                }
                if (next != null) {
                    yield next.generateArgumentArray(errors, current, sender, args, startIndex + 1);
                }
                yield startIndex + 1 < args.length ? Result.err(ArgumentError.TOO_MANY) : Result.ok();
            }
        };
    }

    public void generateTabComplete(List<String> current, T sender, String[] args, List<Object> mappedArgs, int startIndex) {
        if (varArgType != null) {
            List<Object> currentArgs = new ArrayList<>(mappedArgs);
            List<Object> varArgs = new ArrayList<>();
            for (int i = startIndex; i < args.length - 1; i++) {
                if (!(checkArgument((ignore) -> {
                }, sender, args, mappedArgs, i) instanceof Result.Ok<Object, ArgumentError>(Object value))) return;
                varArgs.add(value);
            }

            currentArgs.add(varArgs.toArray());
            Collection<String> strings = tabCompletes(sender, args, currentArgs, args.length - 1);
            if (strings != null) {
                current.addAll(strings);
            }
            return;
        }

        if (args.length - 1 > startIndex) {
            Result<Object, ArgumentError> checkArgumentResult = checkArgument((ignore) -> {
            }, sender, args, mappedArgs, startIndex);
            if (checkArgumentResult instanceof Result.Ok<Object, ArgumentError>(Object value) && next != null) {
                if (!ignoreAsArgument) {
                    mappedArgs.add(value);
                }
                next.generateTabComplete(current, sender, args, mappedArgs, startIndex + 1);
                return;
            }
            if (optional != null && next != null) {
                next.generateTabComplete(current, sender, args, mappedArgs, startIndex);
            }
            return;
        }

        Collection<String> strings = tabCompletes(sender, args, mappedArgs, startIndex);
        if (strings != null) {
            current.addAll(strings);
        }
        if (optional != null && next != null) {
            next.generateTabComplete(current, sender, args, mappedArgs, startIndex);
        }
    }

    private Collection<String> tabCompletes(T sender, String[] args, List<Object> mappedArgs, int startIndex) {
        return TabCompletionCache.tabComplete(sender, args[startIndex], (AbstractTypeMapper<Object, ?>) typeMapper, () ->
                Result.catching(Throwable.class, () -> typeMapper.tabCompletes(sender, new PreviousArguments(Arrays.copyOf(args, startIndex), mappedArgs.toArray()), args[startIndex]))
                        .orElseThrow(e -> CommandFrameworkException.commandPartExceptions("tabcompleting", e, args[startIndex], getType(), parameter.getDeclaringExecutable(), parameterIndex)));
    }

    private Result<Object, ArgumentError> checkArgument(Consumer<Runnable> errors, T sender, String[] args, List<Object> mappedArgs, int index) {
        Result<Object, Exception> mapped = Result.catching(Exception.class, () -> typeMapper.map(sender, new PreviousArguments(Arrays.copyOf(args, index), mappedArgs.toArray()), args[index]));
        if (!(mapped instanceof Result.Ok<Object, Exception>(Object mappedValue))) {
            return Result.err(ArgumentError.UNMAPPABLE);
        }

        // Every validator runs, so each can report its error; after the first rejection they see null.
        Object value = mappedValue;
        boolean success = true;
        for (AbstractValidator<T, Object> validator : validators) {
            Object current = value;
            boolean valid = Result.catching(Throwable.class, () -> validator.validate(sender, current, (s, objects) -> {
                errors.accept(() -> {
                    command.sendMessage(sender, s, objects);
                });
            })).orElseThrow(e -> CommandFrameworkException.commandPartExceptions("validating", e, args[index], getType(), parameter.getDeclaringExecutable(), parameterIndex));
            if (!valid) {
                success = false;
                value = null;
            }
        }
        return success ? Result.ok(value) : Result.err(ArgumentError.REJECTED);
    }

    public Class<?> getType() {
        return varArgType != null ? varArgType : parameter.getType();
    }
}
