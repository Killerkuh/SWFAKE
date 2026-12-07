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

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

public class SubCommand<T> implements Comparable<SubCommand<T>> {

    private AbstractSWCommand<T> abstractSWCommand;
    Method method;
    String[] description;
    String[] subCommand;
    private Predicate<T> senderPredicate;
    private Function<T, ?> senderFunction;
    AbstractValidator<T, T> validator;
    boolean noTabComplete;

    private Parameter[] parameters;

    private CommandPart<T> commandPart;

    boolean isHelp = false;

    private SubCommand(AbstractSWCommand<T> abstractSWCommand, Method method, String[] subCommand, String[] description, boolean noTabComplete, AbstractValidator<T, T> validator, CommandPart<T> commandPart) {
        this.abstractSWCommand = abstractSWCommand;
        this.method = method;
        this.subCommand = subCommand;
        this.description = description;
        this.noTabComplete = noTabComplete;
        this.validator = validator;
        this.commandPart = commandPart;

        parameters = method.getParameters();
        if (commandPart != null) isHelp = commandPart.isHelp();

        senderPredicate = t -> parameters[0].getType().isAssignableFrom(t.getClass());
        senderFunction = t -> parameters[0].getType().cast(t);
    }

    /** Fails with a description of what is wrong with the declaration of the method. */
    static <T> Result<SubCommand<T>, String> create(AbstractSWCommand<T> abstractSWCommand, Method method, String[] subCommand, Map<String, AbstractTypeMapper<T, ?>> localTypeMapper, Map<String, AbstractValidator<T, ?>> localValidator, String[] description, boolean noTabComplete) {
        method.setAccessible(true);
        Parameter[] parameters = method.getParameters();
        return senderValidator(parameters[0], localValidator)
                .flatMap(validator -> generateCommandPart(abstractSWCommand, subCommand, parameters, localTypeMapper, localValidator)
                        .map(commandPart -> new SubCommand<>(abstractSWCommand, method, subCommand, description, noTabComplete, validator, commandPart)));
    }

    /** {@code null} if the sender has no validator. */
    private static <T> Result<AbstractValidator<T, T>, String> senderValidator(Parameter sender, Map<String, AbstractValidator<T, ?>> localValidator) {
        AbstractSWCommand.Validator validator = sender.getAnnotation(AbstractSWCommand.Validator.class);
        if (validator == null) return Result.ok(null);
        return SWCommandUtils.getValidator(validator, sender.getType(), localValidator).map(found -> {
            AbstractValidator<T, T> current = (AbstractValidator<T, T>) found;
            if (!validator.invert()) return current;
            return (commandSender, value, messageSender) -> !current.validate(commandSender, value, messageSender);
        });
    }

    @Override
    public int compareTo(SubCommand<T> o) {
        int tLength = parameters.length + subCommand.length;
        int oLength = o.parameters.length + o.subCommand.length;

        boolean tVarArgs = parameters[parameters.length - 1].isVarArgs();
        boolean oVarArgs = o.parameters[o.parameters.length - 1].isVarArgs();

        if (tVarArgs) tLength *= -1;
        if (oVarArgs) oLength *= -1;

        if (tVarArgs && oVarArgs) return Integer.compare(tLength, oLength);

        return -Integer.compare(tLength, oLength);
    }

    boolean invoke(Consumer<Runnable> errors, T sender, String alias, String[] args) {
        return switch (Result.catching(Exception.class, () -> tryInvoke(errors, sender, args))) {
            case Result.Ok(var invoked) -> invoked;
            case Result.Err(CommandFrameworkException e) -> throw e;
            case Result.Err(InvocationTargetException e) -> throw new CommandFrameworkException(e, alias, args);
            case Result.Err(var e) -> throw new SecurityException(e.getMessage(), e);
        };
    }

    /** {@code false} if this subcommand does not apply to the sender or arguments, {@code true} if its method ran. */
    private boolean tryInvoke(Consumer<Runnable> errors, T sender, String[] args) throws ReflectiveOperationException {
        if (!senderPredicate.test(sender)) {
            return false;
        }

        List<Object> objects = new ArrayList<>();
        if (commandPart == null) {
            if (args.length != 0) {
                return false;
            }
        } else if (commandPart.generateArgumentArray(errors, objects, sender, args, 0).isErr()) {
            return false;
        }
        if (validator != null) {
            if (!validator.validate(sender, sender, (s, objectArgs) -> {
                abstractSWCommand.sendMessage(sender, s, objectArgs);
            })) {
                return false;
            }
        }
        objects.add(0, senderFunction.apply(sender));
        method.invoke(abstractSWCommand, objects.toArray());
        return true;
    }

    List<String> tabComplete(T sender, String[] args) {
        if (validator != null && !validator.validate(sender, sender, (s, objects) -> {
        })) {
            return null;
        }
        if (commandPart == null) {
            return null;
        }
        List<String> list = new ArrayList<>();
        commandPart.generateTabComplete(list, sender, args, new ArrayList<>(), 0);
        return list;
    }

    private static <T> Result<CommandPart<T>, String> generateCommandPart(AbstractSWCommand<T> command, String[] subCommand, Parameter[] parameters, Map<String, AbstractTypeMapper<T, ?>> localTypeMapper, Map<String, AbstractValidator<T, ?>> localValidator) {
        CommandPart<T> first = null;
        CommandPart<T> current = null;
        for (String s : subCommand) {
            CommandPart<T> commandPart = CommandPart.literal(command, s);
            commandPart.addValidator((AbstractValidator<T, Object>) NULL_FILTER);
            commandPart.setIgnoreAsArgument(true);
            if (current != null) {
                current.setNext(commandPart);
            }
            current = commandPart;
            if (first == null) {
                first = current;
            }
        }
        for (int i = 1; i < parameters.length; i++) {
            Parameter parameter = parameters[i];
            int parameterIndex = i;
            Class<?> varArgType = parameter.isVarArgs() ? parameter.getType().getComponentType() : null;
            AbstractSWCommand.OptionalValue optionalValue = parameter.getAnnotation(AbstractSWCommand.OptionalValue.class);

            CommandPart<T> commandPart;
            switch (handleImplicitTypeMapper(parameter, localTypeMapper).flatMap(typeMapper -> CommandPart.argument(command, typeMapper, varArgType, optionalValue != null ? optionalValue.value() : null, parameter, parameterIndex))) {
                case Result.Ok(var part) -> commandPart = part;
                case Result.Err(var error) -> {
                    return Result.err("parameter '" + parameter + "': " + error);
                }
            }
            commandPart.setOnlyUseIfNoneIsGiven(optionalValue != null && optionalValue.onlyUINIG());
            if (handleImplicitTypeValidator(parameter, commandPart, localValidator) instanceof Result.Err(var error)) {
                return Result.err("parameter '" + parameter + "': " + error);
            }
            if (parameter.getAnnotation(AbstractSWCommand.AllowNull.class) == null) {
                commandPart.addValidator((AbstractValidator<T, Object>) NULL_FILTER);
            }
            if (current != null) {
                current.setNext(commandPart);
            }
            current = commandPart;
            if (first == null) {
                first = current;
            }
        }
        return Result.ok(first);
    }

    private static <T> Result<AbstractTypeMapper<T, Object>, String> handleImplicitTypeMapper(Parameter parameter, Map<String, AbstractTypeMapper<T, ?>> localTypeMapper) {
        Class<?> type = parameter.getType();
        if (parameter.isVarArgs()) {
            type = type.getComponentType();
        }

        Annotation[] annotations = parameter.getAnnotations();
        Executable sourceFactory = null;
        Annotation sourceAnnotation = null;
        List<Executable> parentFactories = new ArrayList<>();
        List<Annotation> parentAnnotations = new ArrayList<>();
        for (Annotation annotation : annotations) {
            CommandMetaData.ImplicitTypeMapper implicitTypeMapper = annotation.annotationType().getAnnotation(CommandMetaData.ImplicitTypeMapper.class);
            if (implicitTypeMapper == null) continue;
            Class<?> clazz = implicitTypeMapper.handler();
            if (!AbstractTypeMapper.class.isAssignableFrom(clazz)) continue;
            Executable factory = handlerFactory(clazz);
            if (factory == null) continue;
            if (needsTypeMapper(factory)) {
                parentFactories.add(factory);
                parentAnnotations.add(annotation);
            } else {
                if (sourceAnnotation != null) {
                    return Result.err("Multiple source type mappers found");
                }
                sourceFactory = factory;
                sourceAnnotation = annotation;
            }
        }

        Result<AbstractTypeMapper<T, Object>, String> current;
        if (sourceAnnotation != null) {
            current = createInstance(sourceFactory, sourceAnnotation, type, localTypeMapper);
        } else {
            current = SWCommandUtils.getTypeMapper(parameter, localTypeMapper).map(typeMapper -> (AbstractTypeMapper<T, Object>) typeMapper);
        }
        for (int i = 0; i < parentFactories.size(); i++) {
            Executable factory = parentFactories.get(i);
            Annotation annotation = parentAnnotations.get(i);
            Class<?> finalType = type;
            current = current.flatMap(inner -> createInstance(factory, annotation, finalType, localTypeMapper, inner));
        }
        return current;
    }

    /**
     * The public static {@code create} method of a handler that returns a {@link Result},
     * or its only public constructor if it has no such method.
     */
    private static Executable handlerFactory(Class<?> handler) {
        for (Method method : handler.getMethods()) {
            if (method.getName().equals("create") && Modifier.isStatic(method.getModifiers()) && Result.class.isAssignableFrom(method.getReturnType())) {
                return method;
            }
        }
        Constructor<?>[] constructors = handler.getConstructors();
        return constructors.length == 1 ? constructors[0] : null;
    }

    private static boolean needsTypeMapper(Executable factory) {
        for (Class<?> parameterType : factory.getParameterTypes()) {
            if (AbstractTypeMapper.class.isAssignableFrom(parameterType)) {
                return true;
            }
        }
        return false;
    }

    private static <T> Result<Void, String> handleImplicitTypeValidator(Parameter parameter, CommandPart<T> commandPart, Map<String, AbstractValidator<T, ?>> localValidator) {
        Annotation[] annotations = parameter.getAnnotations();
        Map<Integer, List<AbstractValidator<T, Object>>> validators = new HashMap<>();
        for (Annotation annotation : annotations) {
            CommandMetaData.ImplicitValidator implicitValidator = annotation.annotationType().getAnnotation(CommandMetaData.ImplicitValidator.class);
            if (implicitValidator == null) continue;
            Class<?> clazz = implicitValidator.handler();
            if (!AbstractValidator.class.isAssignableFrom(clazz)) continue;
            Executable factory = handlerFactory(clazz);
            if (factory == null) continue;
            switch (SubCommand.<AbstractValidator<T, Object>>createInstance(factory, annotation, commandPart.getType(), localValidator)) {
                case Result.Ok(var validator) -> validators.computeIfAbsent(implicitValidator.order(), integer -> new ArrayList<>()).add(validator);
                case Result.Err(var error) -> {
                    return Result.err(error);
                }
            }
        }
        List<Integer> keys = new ArrayList<>(validators.keySet());
        keys.sort(Integer::compareTo);
        for (Integer key : keys) {
            List<AbstractValidator<T, Object>> list = validators.get(key);
            for (AbstractValidator<T, Object> validator : list) {
                commandPart.addValidator(validator);
            }
        }
        return Result.ok();
    }

    @SuppressWarnings("unchecked")
    private static <T> Result<T, String> createInstance(Executable factory, Object... parameter) {
        List<Object> objects = new ArrayList<>();
        for (Class<?> clazz : factory.getParameterTypes()) {
            Object found = null;
            for (Object o : parameter) {
                if (clazz.isAssignableFrom(o.getClass())) {
                    found = o;
                    break;
                }
            }
            if (found == null) {
                return Result.err("Could not find type " + clazz + " for " + factory);
            }
            objects.add(found);
        }
        Result<Object, ReflectiveOperationException> created = Result.catching(ReflectiveOperationException.class, () -> factory instanceof Constructor<?> constructor
                ? constructor.newInstance(objects.toArray())
                : ((Method) factory).invoke(null, objects.toArray()));
        return switch (created) {
            case Result.Ok(Result<?, ?> result) -> (Result<T, String>) result;
            case Result.Ok(var instance) -> Result.ok((T) instance);
            case Result.Err(InvocationTargetException e) -> Result.err("Could not create " + factory.getDeclaringClass().getName() + ": " + e.getCause());
            case Result.Err(var e) -> Result.err("Could not create " + factory.getDeclaringClass().getName() + ": " + e);
        };
    }

    private static final AbstractValidator<?, Object> NULL_FILTER = (sender, value, messageSender) -> value != null;
}
