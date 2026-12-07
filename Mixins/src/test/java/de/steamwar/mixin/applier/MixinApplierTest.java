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

package de.steamwar.mixin.applier;

import de.steamwar.mixin.Patched;
import de.steamwar.mixin.fixture.fingerprint.*;
import de.steamwar.mixin.fixture.invalid.*;
import de.steamwar.mixin.fixture.target.*;
import de.steamwar.mixin.fixture.upstream.*;
import de.steamwar.mixin.fixture.valid.*;
import org.junit.Test;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.function.UnaryOperator;

import static de.steamwar.mixin.Fixtures.*;
import static org.junit.Assert.*;

public class MixinApplierTest {

    private static Class<?> server() {
        return patch(Server.class, ServerMixin.class, ServerMultiplyMixin.class);
    }

    @Test
    public void addedConstructorsAssignFinalFields() throws ReflectiveOperationException {
        Class<?> packet = patch(Packet.class, PacketMixin.class);
        Object empty = create(packet);
        assertEquals(0, call(empty, "id"));
        Object filled = create(packet, 7, 2);
        assertEquals(7, call(filled, "id"));
        assertEquals(2, call(filled, "action"));
    }

    @Test
    public void overwrittenConstructor() throws ReflectiveOperationException {
        Object packet = create(patch(Packet.class, PacketMixin.class), new Object(), 3);
        assertEquals(-1, call(packet, "id"));
        assertEquals(3, call(packet, "action"));
    }

    @Test
    public void overwrittenMethod() throws ReflectiveOperationException {
        assertEquals(40, call(create(server()), "tickRate"));
    }

    @Test
    public void surroundsNestInNameOrder() throws ReflectiveOperationException {
        // original 5 * 2, ServerMixin + 1, ServerMultiplyMixin * 2
        assertEquals(22, call(create(server()), "compute", 5));
    }

    @Test
    public void surroundCallsOriginalFromLambda() throws ReflectiveOperationException {
        assertEquals("Hello SteamWar", call(create(server()), "greet", "SteamWar"));
    }

    @Test
    public void addedStaticFieldConnectsPluginCode() throws ReflectiveOperationException {
        Class<?> server = server();
        set(server, "steamwar$greetHook", (UnaryOperator<String>) s -> s + "!");
        assertEquals("Hello SteamWar!", call(create(server), "greet", "SteamWar"));
    }

    @Test
    public void initializerRunsOnceBeforeSurroundedConstructor() throws ReflectiveOperationException {
        Object server = create(server());
        assertEquals(List.of("init", "constructed"), get(server, "steamwar$log"));
        call(server, "tickRate");
        assertEquals(List.of("init", "constructed", "tick"), get(server, "steamwar$log"));
    }

    @Test
    public void shadowedField() throws ReflectiveOperationException {
        assertEquals("vanilla motd", call(create(server()), "steamwar$motd"));
    }

    @Test
    public void staticInitializer() throws ReflectiveOperationException {
        assertEquals("42", get(server(), "STEAMWAR_ID"));
    }

    @Test
    public void classWithoutMixinsIsUntouched() {
        assertNull(new MixinApplier(nodes(ServerMixin.class)).apply(bytes(Packet.class)));
    }

    @Test
    public void modifyConstant() throws ReflectiveOperationException {
        Class<?> constants = patch(Constants.class, ConstantsMixin.class);
        Object instance = create(constants);
        assertEquals(40, call(instance, "ticks"));
        assertEquals(1 + 3 + 10, call(instance, "sum", 1));
        assertEquals(123456789013L, call(instance, "big"));
        assertEquals(2.5f, call(instance, "scale"));
        assertEquals(0.5, call(instance, "ratio"));
        assertEquals("hello world", call(instance, "text"));
        assertEquals(Integer.class, call(instance, "type"));
        assertEquals(false, call(instance, "flag"));
        assertEquals('b', call(instance, "letter"));
        assertEquals((byte) 13, call(instance, "smallByte"));
        assertEquals((short) 1001, call(instance, "smallShort"));
        assertEquals(101, call(instance, "overloaded", 100));
        assertEquals(100, call(instance, "overloaded"));
        assertEquals(43, call(constants, "staticValue"));
        assertEquals(8, call(instance, "base"));
        assertEquals(5, call(create(constants, 5), "base"));
    }

    @Test
    public void constantReplacedByStaticField() throws ReflectiveOperationException {
        Class<?> constants = patch(Constants.class, ConstantsMixin.class);
        Object instance = create(constants);
        // The static initializer of the mixin set it
        assertEquals(128, call(instance, "limit"));
        set(constants, "steamwar$limit", 256);
        assertEquals(256, call(instance, "limit"));
    }

    @Test
    public void constantReplacedByInstanceField() throws ReflectiveOperationException {
        Class<?> constants = patch(Constants.class, ConstantsMixin.class);
        Object instance = create(constants);
        assertEquals(0, call(instance, "perInstance"));
        var field = constants.getDeclaredField("steamwar$perInstance");
        field.set(instance, 9);
        assertEquals(9, call(instance, "perInstance"));
    }

    @Test
    public void constantReplacedByShadowedField() throws ReflectiveOperationException {
        // base is 8: Constants() passes 7, which ConstantsMixin raises to 8
        assertEquals(8, call(create(patch(Constants.class, ConstantsMixin.class)), "fromBase"));
    }

    @Test
    public void constantAnnotationsRepeatWithOrdinalLists() throws ReflectiveOperationException {
        Object instance = create(patch(Constants.class, ConstantsMixin.class));
        // x * 5 + x * 5 + x * 5 with the first and third 5 replaced by 1
        assertEquals(1 + 5 + 1, call(instance, "fives", 1));
        assertEquals(2, call(instance, "moreFives", 2));
        // One field replacing constants in two methods
        assertEquals(70, call(instance, "sevenA"));
        assertEquals(70, call(instance, "sevenB"));
    }

    @Test
    public void redirectAllCalls() throws ReflectiveOperationException {
        // Both length() calls and the static twice(1) are redirected
        assertEquals(10 + 10 + 100, call(create(patch(Calls.class, CallsMixin.class)), "run", "ab"));
    }

    @Test
    public void redirectSomeCallsInSeveralMethods() throws ReflectiveOperationException {
        Object calls = create(patch(Calls.class, CallsMixin.class));
        assertEquals(20 + 2 + 20, call(calls, "three", "ab"));
        assertEquals(20, call(calls, "other", "ab"));
    }

    @Test
    public void redirectFieldReadAndWrite() throws ReflectiveOperationException {
        // field = 5 is written as 50, the read of counter returns 7
        assertEquals(50 + 7, call(create(patch(Calls.class, CallsMixin.class)), "readWrite"));
    }

    @Test
    public void redirectPassesSelfOfMixinType() throws ReflectiveOperationException {
        Object calls = create(patch(Calls.class, SelfMixin.class));
        calls.getClass().getField("field").setInt(calls, 4);
        assertEquals(2 * 4, call(calls, "scaled", "ab"));
    }

    @Test
    public void redirectPassesSelfOfTargetType() throws ReflectiveOperationException {
        // field = 5, then the read of counter returns field + 1
        assertEquals(5 + 6, call(create(patch(Calls.class, SelfMixin.class)), "readWrite"));
    }

    @Test
    public void selfHasToBeLast() {
        assertMessage("the @Self parameter has to be the last one", Calls.class, SelfNotLastMixin.class);
    }

    @Test
    public void selfHasToBeMixinOrTarget() {
        assertMessage("the @Self parameter has to be of the mixin type or " + Calls.class.getName(), Calls.class, SelfWrongTypeMixin.class);
    }

    @Test
    public void selfNeedsInstanceMethod() {
        assertMessage("staticLength(Ljava/lang/String;)I is static, it has no instance for @Self", Calls.class, SelfInStaticMixin.class);
    }

    @Test
    public void selfNotBeforeSuper() {
        assertMessage("redirected before super(...), where this cannot be passed as @Self", LengthChild.class, SelfBeforeSuperMixin.class);
    }

    @Test
    public void redirectMarker() {
        ClassNode marked = patchNode(true, Calls.class, CallsMixin.class);
        assertEquals(List.of("@Redirect.Call java.lang.String.length -> steamwar$some() by " + CallsMixin.class.getName()), marker(method(marked, "other", "(Ljava/lang/String;)I").invisibleAnnotations));
    }

    @Test
    public void mixinWithSeveralTargets() throws ReflectiveOperationException {
        assertEquals(2, call(create(patch(TargetA.class, MultiTargetMixin.class)), "steamwar$twice"));
        assertEquals(4, call(create(patch(TargetB.class, MultiTargetMixin.class)), "steamwar$twice"));
    }

    @Test
    public void severalTargetsListOneFingerprintEach() {
        assertEquals(List.of(), fingerprintProblems(TargetA.class, MultiOverwriteMixin.class));
        assertEquals(List.of(), fingerprintProblems(TargetB.class, MultiOverwriteMixin.class));

        List<String> problems = fingerprintProblems(TargetA.class, MultiMissingMixin.class);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0), problems.get(0).endsWith("add \"bb6cb39b\" to since (comma separated, one per target)"));
    }

    @Test
    public void mutableShadowedField() throws ReflectiveOperationException {
        Class<?> server = patch(Server.class, MutableMixin.class);
        assertFalse(Modifier.isFinal(server.getDeclaredField("motd").getModifiers()));
        Object instance = create(server);
        call(instance, "steamwar$setMotd", "changed");
        assertEquals("changed", get(instance, "motd"));
    }

    @Test
    public void addedInterface() throws ReflectiveOperationException {
        Object packet = create(patch(Packet.class, InterfaceMixin.class), 5, 1);
        assertTrue(packet instanceof IntSupplier);
        assertEquals(5, ((IntSupplier) packet).getAsInt());
    }

    private static final String HIDDEN = "de.steamwar.mixin.fixture.target.Secret$Hidden";

    @Test
    public void accessibleShadowedMembers() throws ReflectiveOperationException {
        Class<?> secret = patch(Secret.class, SecretMixin.class);
        assertTrue(Modifier.isPublic(secret.getDeclaredField("hidden").getModifiers()));
        assertTrue(Modifier.isPublic(secret.getDeclaredConstructor(String.class).getModifiers()));
        int compute = secret.getDeclaredMethod("compute").getModifiers();
        assertTrue(Modifier.isPublic(compute));
        // so making it public does not let subclasses override it
        assertTrue(Modifier.isFinal(compute));
        int name = secret.getDeclaredMethod("name").getModifiers();
        assertTrue(Modifier.isPublic(name) && !Modifier.isFinal(name));
        assertEquals(41, secret.getMethod("compute").invoke(secret.getConstructor().newInstance()));
    }

    @Test
    public void accessibleNestedClass() throws ReflectiveOperationException {
        Class<?> hidden = patch(Class.forName(HIDDEN), HiddenMixin.class);
        assertTrue(Modifier.isPublic(hidden.getModifiers()));
        assertTrue(Modifier.isPublic(hidden.getDeclaredConstructor(int.class).getModifiers()));
        assertTrue(Modifier.isPublic(hidden.getDeclaredField("value").getModifiers()));

        ClassNode node = patchNode(false, Class.forName(HIDDEN), HiddenMixin.class);
        assertTrue((node.access & Opcodes.ACC_PUBLIC) != 0);
    }

    @Test
    public void accessibleNestedClassInOuterClass() {
        MixinApplier applier = new MixinApplier(nodes(HiddenMixin.class));
        assertTrue(applier.targets().contains(Type.getInternalName(Secret.class)));

        ClassNode outer = patchNode(false, Secret.class, HiddenMixin.class);
        InnerClassNode entry = outer.innerClasses.stream().filter(i -> i.name.equals(HIDDEN.replace('.', '/'))).findFirst().orElseThrow();
        assertTrue((entry.access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((entry.access & Opcodes.ACC_PRIVATE) == 0);
    }

    @Test
    public void accessibleNeedsShadow() {
        assertMessage("@Accessible field steamwar$value: only works together with @Shadow", Secret.class, AccessibleWithoutShadowMixin.class);
    }

    @Test
    public void shadowedConstructorHasToExist() {
        assertMessage("@Shadow <init>(I)V: no such constructor in target", Secret.class, MissingShadowConstructorMixin.class);
    }

    @Test
    public void copyConstructorCopiesEveryField() throws ReflectiveOperationException {
        Class<?> copyable = patch(Copyable.class, CopyableMixin.class);
        Object original = create(copyable, "original", 5);
        assertEquals("initialized", get(original, "steamwar$tag"));
        copyable.getField("steamwar$tag").set(original, "changed");
        int instances = (Integer) get(copyable, "instances");

        Object copy = create(copyable, original);
        assertNotSame(original, copy);
        // final field, normal field and the field added by the mixin
        assertEquals("original", call(copy, "name"));
        assertEquals(5, call(copy, "count"));
        // the initializer does not run for copies, the value comes from the original
        assertEquals("changed", get(copy, "steamwar$tag"));
        // neither does the code of the original constructors
        assertEquals(instances, get(copyable, "instances"));
    }

    @Test
    public void copyConstructorMarker() {
        ClassNode marked = patchNode(true, Copyable.class, CopyableMixin.class);
        String desc = "(" + Type.getDescriptor(Copyable.class) + ")V";
        assertEquals(List.of("@CopyConstructor by " + CopyableMixin.class.getName()), marker(method(marked, "<init>", desc).invisibleAnnotations));
    }

    @Test
    public void copyConstructorParameter() {
        assertMessage("has to take exactly one parameter of type " + Copyable.class.getName(), Copyable.class, CopyWrongParameterMixin.class);
    }

    @Test
    public void copyConstructorNeedsObjectSuperclass() {
        assertMessage("the target extends " + Copyable.class.getName() + ", fields of superclasses cannot be copied", CopyableChild.class, CopySubclassMixin.class);
    }

    @Test
    public void extendableClassAndMethods() throws ReflectiveOperationException {
        Class<?> sealed = patch(Sealed.class, SealedMixin.class);
        assertFalse(Modifier.isFinal(sealed.getModifiers()));
        assertFalse(Modifier.isFinal(sealed.getDeclaredMethod("value").getModifiers()));
        int secret = sealed.getDeclaredMethod("secret").getModifiers();
        assertTrue(Modifier.isPublic(secret) && !Modifier.isFinal(secret));
    }

    @Test
    public void extendableNestedClass() {
        ClassNode inner = patchNode(false, Sealed.Inner.class, SealedInnerMixin.class);
        assertEquals(0, inner.access & Opcodes.ACC_FINAL);

        // javac reads the flags of nested classes from the outer class as well
        ClassNode outer = patchNode(false, Sealed.class, SealedInnerMixin.class);
        InnerClassNode entry = outer.innerClasses.stream().filter(i -> i.name.equals(Type.getInternalName(Sealed.Inner.class))).findFirst().orElseThrow();
        assertEquals(0, entry.access & Opcodes.ACC_FINAL);
    }

    @Test
    public void extendablePrivateMethodNeedsAccessible() {
        assertMessage("private methods cannot be overridden, add @Accessible", Sealed.class, ExtendablePrivateMixin.class);
    }

    @Test
    public void extendableNeedsShadow() {
        assertMessage("@Extendable steamwar$value()I: only works on @Shadow methods", Sealed.class, ExtendableWithoutShadowMixin.class);
    }

    @Test
    public void priorityDecidesTheOrder() throws ReflectiveOperationException {
        // Name order: ServerMixin (+1), then ServerMultiplyMixin (*2) wraps it: (5 * 2 + 1) * 2
        assertEquals(22, call(create(patch(Server.class, ServerMixin.class, ServerMultiplyMixin.class)), "compute", 5));
        // ServerPriorityMixin (*2) sorts after ServerMixin by name, but priority 500 applies it first: 5 * 2 * 2 + 1
        assertEquals(21, call(create(patch(Server.class, ServerMixin.class, ServerPriorityMixin.class)), "compute", 5));
    }

    @Test
    public void levelDecidesTheOrderOfEqualPriorities() throws ReflectiveOperationException {
        // ServerMixin (+1) has the higher level, so ServerMultiplyMixin (*2) goes first and ServerMixin wraps it: 5 * 2 * 2 + 1
        byte[] patched = new MixinApplier(nodes(ServerMixin.class, ServerMultiplyMixin.class), false, MixinApplier.Fingerprints.IGNORE, Map.of(name(ServerMixin.class), 1)).apply(bytes(Server.class));
        assertEquals(21, call(create(define(Server.class, patched)), "compute", 5));
        // Priority wins over the level: ServerPriorityMixin (*2, priority 500) still goes first
        patched = new MixinApplier(nodes(ServerMixin.class, ServerPriorityMixin.class), false, MixinApplier.Fingerprints.IGNORE, Map.of(name(ServerPriorityMixin.class), 5)).apply(bytes(Server.class));
        assertEquals(21, call(create(define(Server.class, patched)), "compute", 5));
    }

    @Test
    public void higherLevelsShadowWhatLowerLevelsAdd() throws ReflectiveOperationException {
        // By name DownstreamMixin goes first, the field it shadows does not exist yet
        assertMessage("@Shadow field steamwar$counter I: no such field in target", Server.class, DownstreamMixin.class, UpstreamMixin.class);

        byte[] patched = new MixinApplier(nodes(DownstreamMixin.class, UpstreamMixin.class), false, MixinApplier.Fingerprints.IGNORE, Map.of(name(DownstreamMixin.class), 1)).apply(bytes(Server.class));
        assertEquals(11, call(define(Server.class, patched), "steamwar$next"));
    }

    private static String name(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    @Test
    public void redirectHandlerHasToBeStatic() {
        assertMessage("redirect handlers have to be static methods", Calls.class, InstanceRedirectMixin.class);
    }

    @Test
    public void redirectWithoutMatchListsCalls() {
        assertMessage("no call java.lang.String.length matching steamwar$length(Ljava/lang/String;)J (calls named length: [java.lang.String.length()I])", Calls.class, NoMatchingCallMixin.class);
    }

    @Test
    public void redirectOrdinalTooHigh() {
        assertMessage("ordinal 3, but three(Ljava/lang/String;)I has only 3 occurrences of java.lang.String.length", Calls.class, RedirectOrdinalTooHighMixin.class);
    }

    @Test
    public void mutableNeedsShadow() {
        assertMessage("@Mutable field steamwar$value: only works together with @Shadow", Server.class, MutableWithoutShadowMixin.class);
    }

    @Test
    public void fingerprintMissing() {
        List<String> problems = fingerprintProblems(Server.class, MissingMixin.class);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0), problems.get(0).endsWith("@Surround compute(I)I: in compute(I)I add since = \"f8376852\""));
    }

    @Test
    public void fingerprintMatches() {
        assertEquals(List.of(), fingerprintProblems(Server.class, FingerprintedMixin.class));
    }

    @Test
    public void fingerprintOutdated() {
        List<String> problems = fingerprintProblems(Server.class, OutdatedMixin.class);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0), problems.get(0).endsWith("compute(I)I changed since \"00000000\", review the mixin, then set since = \"f8376852\""));
    }

    @Test
    public void fingerprintsAreCollectedForAllChanges() {
        // ServerMixin: overwrite tickRate, surround the constructor, greet and compute; ServerMultiplyMixin: compute
        assertEquals(5, fingerprintProblems(Server.class, ServerMixin.class, ServerMultiplyMixin.class).size());
    }

    @Test
    public void fingerprintsAreIgnoredWithoutCheck() {
        assertNotNull(new MixinApplier(nodes(MissingMixin.class)).apply(bytes(Server.class)));
    }

    @Test
    public void agentAcceptsMatchingFingerprint() {
        assertNotNull(new MixinApplier(nodes(FingerprintedMixin.class), false, MixinApplier.Fingerprints.ENFORCE).apply(bytes(Server.class)));
    }

    @Test
    public void agentFailsOnOutdatedFingerprint() {
        MixinApplier applier = new MixinApplier(nodes(OutdatedMixin.class), false, MixinApplier.Fingerprints.ENFORCE);
        MixinException e = assertThrows(MixinException.class, () -> applier.apply(bytes(Server.class)));
        assertTrue(e.getMessage(), e.getMessage().contains("is not the one the mixin was built against"));
        assertTrue(e.getMessage(), e.getMessage().contains("The server runs a different jar than the build"));
    }

    @Test
    public void agentSkipsFailingOptionalMixin() {
        MixinApplier applier = new MixinApplier(nodes(FingerprintedMixin.class, OptionalOutdatedMixin.class), false, MixinApplier.Fingerprints.ENFORCE);
        List<String> skipped = new ArrayList<>();
        byte[] result = applier.applyOrSkipOptional(bytes(Server.class), (mixin, e) -> skipped.add(mixin));
        assertEquals(List.of(name(OptionalOutdatedMixin.class)), skipped);
        assertNotNull(result);
        assertNotNull(define(Server.class, result));
    }

    @Test
    public void agentStillFailsOnRequiredMixin() {
        MixinApplier applier = new MixinApplier(nodes(OutdatedMixin.class, OptionalOutdatedMixin.class), false, MixinApplier.Fingerprints.ENFORCE);
        assertThrows(MixinException.class, () -> applier.applyOrSkipOptional(bytes(Server.class), (mixin, e) -> {}));
    }

    @Test
    public void optionalMixinMayNotChangeWhatPluginsCompileAgainst() {
        assertMessage("Not allowed: @Accessible/@Mutable field hidden, non-private @Add field steamwar$counter", Secret.class, OptionalAccessibleMixin.class);
    }

    @Test
    public void agentFailsOnMissingFingerprint() {
        MixinApplier applier = new MixinApplier(nodes(MissingMixin.class), false, MixinApplier.Fingerprints.ENFORCE);
        MixinException e = assertThrows(MixinException.class, () -> applier.apply(bytes(Server.class)));
        assertTrue(e.getMessage(), e.getMessage().contains("has no since fingerprint"));
    }

    @Test
    public void fingerprintIgnoresLineNumbers() {
        assertEquals(Bytecode.fingerprint(returnOne(false)), Bytecode.fingerprint(returnOne(true)));
    }

    @Test
    public void fingerprintSeesCodeChanges() {
        MethodNode two = returnOne(false);
        two.instructions.set(two.instructions.getFirst(), new InsnNode(Opcodes.ICONST_2));
        assertNotEquals(Bytecode.fingerprint(returnOne(false)), Bytecode.fingerprint(two));
    }

    private static MethodNode returnOne(boolean lineNumbers) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "one", "()I", null, null);
        if (lineNumbers) {
            LabelNode label = new LabelNode(new Label());
            method.instructions.add(label);
            method.instructions.add(new LineNumberNode(42, label));
        }
        method.instructions.add(new InsnNode(Opcodes.ICONST_1));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        return method;
    }

    @Test
    public void markersOnlyWhenRequested() {
        ClassNode marked = patchNode(true, Server.class, ServerMixin.class, ServerMultiplyMixin.class);
        assertEquals(List.of("@Surround by " + ServerMixin.class.getName(), "@Surround by " + ServerMultiplyMixin.class.getName()), marker(method(marked, "compute", "(I)I").invisibleAnnotations));
        assertEquals(List.of("@Overwrite by " + ServerMixin.class.getName()), marker(method(marked, "tickRate", "()I").invisibleAnnotations));
        assertTrue(marker(marked.invisibleAnnotations).contains("by " + ServerMixin.class.getName()));

        ClassNode unmarked = patchNode(false, Server.class, ServerMixin.class, ServerMultiplyMixin.class);
        assertNull(marker(method(unmarked, "compute", "(I)I").invisibleAnnotations));
        assertNull(marker(unmarked.invisibleAnnotations));
    }

    @Test
    public void constantMarker() {
        ClassNode marked = patchNode(true, Constants.class, ConstantsMixin.class);
        assertEquals(List.of("@ModifyConstant.Int 20 -> steamwar$ticks() by " + ConstantsMixin.class.getName()), marker(method(marked, "ticks", "()I").invisibleAnnotations));
        assertEquals(List.of("@ModifyConstant.Int 64 -> steamwar$limit by " + ConstantsMixin.class.getName()), marker(method(marked, "limit", "()I").invisibleAnnotations));
    }

    @Test
    public void unannotatedMember() {
        assertMessage("needs @Add, @Shadow", Server.class, UnannotatedMethodMixin.class);
    }

    @Test
    public void fieldInitializer() {
        assertMessage("use @Initializer to initialize added fields", Server.class, FieldInitializerMixin.class);
    }

    @Test
    public void missingTargetMethod() {
        assertMessage("@Overwrite tickRate(I)I: no such method in target", Server.class, MissingMethodMixin.class);
    }

    @Test
    public void wrongSuperclass() {
        assertMessage("the mixin has to extend java.lang.Object", Server.class, WrongSuperclassMixin.class);
    }

    @Test
    public void addedMemberClash() {
        assertMessage("tickRate()I: target already has this method", Server.class, AddClashMixin.class);
    }

    @Test
    public void overwrittenTwice() {
        assertMessage("overwritten by more than one mixin", Server.class, FirstOverwriteMixin.class, SecondOverwriteMixin.class);
    }

    @Test
    public void originalWithoutSurround() {
        assertMessage("this mixin has no @Surround greet", Server.class, OrphanOriginalMixin.class);
    }

    @Test
    public void initializerSignature() {
        assertMessage("has to be an instance method void steamwar$init()", Server.class, InitializerWithParameterMixin.class);
    }

    @Test
    public void constantNotFound() {
        assertMessage("constant 21 not found in ticks()I", Constants.class, MissingConstantMixin.class);
    }

    @Test
    public void constantHandlerType() {
        assertMessage("has to be int name(int original) or int name(), or a field of type int", Constants.class, WrongHandlerTypeMixin.class);
    }

    @Test
    public void constantTypesAreStrict() {
        assertMessage("has to be char name(char original) or char name()", Constants.class, CharAsIntHandlerMixin.class);
    }

    @Test
    public void constantFieldType() {
        assertMessage("@ModifyConstant.Int field steamwar$ticks: has to be of type int", Constants.class, WrongFieldTypeMixin.class);
    }

    @Test
    public void constantTargetOverloaded() {
        assertMessage("overloaded is overloaded, add the descriptor", Constants.class, OverloadedTargetMixin.class);
    }

    @Test
    public void constantBeforeSuperNeedsStaticHandler() {
        assertMessage("used before super(...), the replacement has to be static", Constants.class, InstanceBeforeSuperMixin.class);
    }

    @Test
    public void constantOrdinalTooHigh() {
        assertMessage("ordinal 2, but sum(I)I has only 2 occurrences of 3", Constants.class, OrdinalTooHighMixin.class);
    }

    @Test
    public void notAMixin() {
        MixinException e = assertThrows(MixinException.class, () -> new MixinApplier(nodes(Server.class)));
        assertTrue(e.getMessage(), e.getMessage().contains("is not annotated with @Mixin"));
    }

    private static void assertMessage(String expected, Class<?> target, Class<?>... mixins) {
        String message = fails(target, mixins).getMessage();
        assertTrue("Expected \"" + expected + "\" in: " + message, message.contains(expected));
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static List<String> marker(List<AnnotationNode> annotations) {
        if (annotations == null) return null;
        for (AnnotationNode annotation : annotations) {
            if (annotation.desc.equals(Type.getDescriptor(Patched.class))) return (List<String>) annotation.values.get(1);
        }
        return null;
    }
}
