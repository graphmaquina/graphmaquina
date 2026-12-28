package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.api.WatchCondition.allIn;
import static io.github.graphmaquina.fixtures.SharedReasons.CHILD_ONLY_GOES;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.dsl.StateGraph;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Pins every call a watch dispatch makes to user code that identifies entities: each identity function call and each
 * {@code equals}/{@code hashCode} of the keys they return, in order, for a watched move whose child has no owner, a
 * watched move whose owner does not complete yet, and the move that completes it.
 */
class WatchDispatchCallsCharacterizationTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        OWNER_ONLY_COMPLETES("an owner only completes");

        private final String text;
    }

    /** States shared by both machines. */
    enum Two { A, B }

    /** The only identifier of a child. */
    enum Go { GO }

    /** The only identifier of the owner. */
    enum Done { COMPLETE }

    /** A call that the dispatch makes to the code that identifies the entities. */
    sealed interface Call { }

    /** A call of the identity function for the entity of {@code role}. */
    record Identity(Role role) implements Call { }

    /** A call of the {@code hashCode} of the key of {@code role}. */
    record HashCode(Role role) implements Call { }

    /** A call of the {@code equals} of the key of {@code role} with {@code other}. */
    record Equals(Role role, Object other) implements Call { }

    /** An identity key whose {@code equals} and {@code hashCode} write each call to the shared log. */
    @RequiredArgsConstructor
    static final class Key {
        private final Role role;
        private final List<Call> log;

        @Override
        public boolean equals(Object other) {
            log.add(new Equals(role, other));
            return other instanceof Key key && key.role == role;
        }

        /** The hash of the role's text, which every run has alike, as that of an enum constant is not. */
        @Override
        public int hashCode() {
            log.add(new HashCode(role));
            return role.id().hashCode();
        }

        @Override
        public String toString() {
            return role.id();
        }
    }

    /** The watched entity: a state, a key and its owner, if any. */
    static final class Child {
        private Two state = Two.A;
        private final Key key;
        private Optional<Owner> owner = Optional.empty();

        Child(Role role, List<Call> log) {
            this.key = new Key(role, log);
        }
    }

    /** The watching entity: a state, a key and its children. */
    static final class Owner {
        private Two state = Two.A;
        private final Key key;
        private final List<Child> children = new ArrayList<>();

        Owner(Role role, List<Call> log) {
            this.key = new Key(role, log);
        }
    }

    private static final MachineKey<Child, Two, Go> CHILD = MachineKey.of(Child.class, Two.class, Go.class);
    private static final MachineKey<Owner, Two, Done> OWNER = MachineKey.of(Owner.class, Two.class, Done.class);

    @Test
    void everyIdentityCallOfAWatchDispatchKeepsItsOrder() {
        List<Call> log = new ArrayList<>();
        Owner owner = new Owner(Role.OWNER, log);
        Child first = child(Role.FIRST, owner, log);
        Child second = child(Role.SECOND, owner, log);
        MachineRegistry registry = registry(log);
        Child orphan = new Child(Role.ORPHAN, log);
        log.clear();
        registry.of(CHILD).execute(orphan, Go.GO);
        List<Call> ownerless = drain(log);
        registry.of(CHILD).execute(first, Go.GO);
        List<Call> watched = drain(log);
        registry.of(CHILD).execute(second, Go.GO);
        List<Call> completing = drain(log);
        assertEquals(List.of(new Identity(Role.ORPHAN), new HashCode(Role.ORPHAN), new HashCode(Role.ORPHAN)),
                ownerless);
        assertEquals(List.of(new Identity(Role.FIRST), new HashCode(Role.FIRST), new HashCode(Role.FIRST),
                new Identity(Role.OWNER), new HashCode(Role.OWNER),
                new Identity(Role.FIRST), new Identity(Role.SECOND)), watched);
        assertEquals(List.of(new Identity(Role.SECOND), new HashCode(Role.SECOND), new HashCode(Role.SECOND),
                new Identity(Role.OWNER), new HashCode(Role.OWNER),
                new Identity(Role.FIRST), new Identity(Role.SECOND),
                new Identity(Role.OWNER), new HashCode(Role.OWNER), new HashCode(Role.OWNER)), completing);
        assertEquals(Two.B, owner.state);
    }

    private static Child child(Role role, Owner owner, List<Call> log) {
        Child child = new Child(role, log);
        child.owner = Optional.of(owner);
        owner.children.add(child);
        return child;
    }

    private static MachineRegistry registry(List<Call> log) {
        GraphDefinition<Child, Two, Go> children = StateGraph.define(CHILD).initial(Two.A).terminal(Two.B)
                .statePolicy(Two.A, CHILD_ONLY_GOES).transition(Go.GO, Two.A, Two.B).endTransition().build();
        GraphDefinition<Owner, Two, Done> owners = StateGraph.define(OWNER).initial(Two.A).terminal(Two.B)
                .statePolicy(Two.A, Reason.OWNER_ONLY_COMPLETES).transition(Done.COMPLETE, Two.A, Two.B)
                .endTransition().watch(Two.A, CHILD, (Owner node) -> node.children, (Child child) -> child.owner)
                .when(allIn(Two.B)).execute(Done.COMPLETE).endWatch().build();
        return MachineRegistry.builder()
                .add(StateMachines.from(children).state((Child node) -> node.state,
                        (Child node, Two to) -> node.state = to).identity((Child node) -> identity(node.key, log)))
                .add(StateMachines.from(owners).state((Owner node) -> node.state,
                        (Owner node, Two to) -> node.state = to).identity((Owner node) -> identity(node.key, log)))
                .build();
    }

    private static Key identity(Key key, List<Call> log) {
        log.add(new Identity(key.role));
        return key;
    }

    /** The calls that {@code log} holds, which leave it. */
    private static List<Call> drain(List<Call> log) {
        List<Call> drained = List.copyOf(log);
        log.clear();
        return drained;
    }
}
