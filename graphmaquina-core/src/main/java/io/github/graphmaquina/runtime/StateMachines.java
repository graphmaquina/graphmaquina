package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.WatchSpec;
import io.github.graphmaquina.internal.Messages;
import io.github.graphmaquina.internal.StateMember;
import io.github.graphmaquina.internal.Subject;
import java.time.Duration;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Function;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/** Builds machines from a {@link GraphDefinition}. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class StateMachines {

    /**
     * What a builder's validation read from its definition, each answer once, before any builder of the build is
     * consumed: the key, whether the machine chains only on advance, whether a state holds a sub-machine, and the watch
     * of each state that declares one, in state order. Building the machine and indexing its watches read these, never
     * the definition, so a build reads nothing of a definition once it consumed a builder.
     */
    record Read<E, S extends Enum<S>, T extends Enum<T>>(MachineKey<E, S, T> key, boolean onAdvanceOnly,
                                                         boolean bindsSubmachines,
                                                         List<WatchSpec<E, S, T, ?, ?, ?>> watches) {
        /** Copies the watches. */
        Read {
            watches = List.copyOf(watches);
        }
    }

    public static <E, S extends Enum<S>, T extends Enum<T>> Builder<E, S, T> from(
            @NonNull GraphDefinition<E, S, T> definition) {
        return new Builder<>(definition);
    }

    /**
     * Single-use and not thread-safe. Once a build that uses it succeeds, standalone or within a registry, every
     * method throws IllegalStateException instead of accepting configuration nothing would read. A build that fails
     * consumes nothing: fix what it reports and build again.
     */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Builder<E, S extends Enum<S>, T extends Enum<T>> {

        @Getter(AccessLevel.PACKAGE)
        private final GraphDefinition<E, S, T> definition;
        private Optional<Function<? super E, ? extends S>> getter = Optional.empty();
        private Optional<BiConsumer<? super E, ? super S>> setter = Optional.empty();
        private Optional<Function<? super E, ?>> identity = Optional.empty();
        private Optional<Duration> asyncTimeout = Optional.empty();
        private Optional<Executor> executor = Optional.empty();
        @Getter(AccessLevel.PACKAGE)
        private Optional<Class<? extends Machine<E, S, T>>> facade = Optional.empty();
        private InstantSource clock = InstantSource.system();
        private boolean trail;
        /** What the last {@link #validate} read from the definition, which {@link #build} uses instead of it. */
        private Optional<Read<E, S, T>> read = Optional.empty();
        private boolean used;

        /**
         * Setters must be total: one that throws a throwable that is not an Error breaks the atomicity of phase 2 and
         * ends the call with a {@code CommitFailedException}.
         */
        public Builder<E, S, T> state(Function<? super E, ? extends S> getter,
                                      BiConsumer<? super E, ? super S> setter) {
            requireUnused();
            Objects.requireNonNull(getter, "getter");
            Objects.requireNonNull(setter, "setter");
            this.getter = Optional.of(getter);
            this.setter = Optional.of(setter);
            return this;
        }

        /** Mandatory within a registry: with JPA, two instances of the same row are distinct objects. */
        public Builder<E, S, T> identity(Function<? super E, ?> identity) {
            requireUnused();
            Objects.requireNonNull(identity, "identity");
            this.identity = Optional.of(identity);
            return this;
        }

        /**
         * The wait budget of every root transaction this machine starts, counted from the moment the root begins
         * executing. It bounds the waits of the root's asynchronous guards and actions, those of every peer the root
         * cascades to, and those of every exit of a sub-machine the root runs: inside a cascade or an exit, the peer
         * or the parent waits under this root's budget, never under its own asyncTimeout. An edge's own timeout can
         * only shorten it. Any positive duration is accepted, and one of {@code Duration.ofNanos(Long.MAX_VALUE)} or
         * more means no limit. Mandatory for a machine with asynchronous transitions, and, within a registry, for a
         * machine whose calls can run an asynchronous edge implicitly: the exit of a binding in which it is the child,
         * a failure route of an implicit edge, an exit that an implicit edge leads to, or an exit selected by a
         * terminal initial descendant of a binding its own edge enters, as {@link MachineRegistry} lists them. Any
         * other machine may leave it out, and then its roots have no deadline: the asynchronous waits
         * of the peers they cascade to, and of the exits those peers' steps run, are unbounded, whatever the own
         * asyncTimeout of those peers and parents, and only an edge that declares a timeout of its own still bounds
         * its action's wait.
         */
        public Builder<E, S, T> asyncTimeout(Duration timeout) {
            requireUnused();
            Objects.requireNonNull(timeout, "timeout");
            if (timeout.isZero() || timeout.isNegative()) {
                throw new IllegalArgumentException("asyncTimeout must be positive");
            }
            this.asyncTimeout = Optional.of(timeout);
            return this;
        }

        /**
         * The executor that runs the calls submitted through {@code async(...)}. Given ForkJoinPool.commonPool() while
         * the common pool's parallelism is below two when the machine is built, the machine runs each call on a new
         * thread instead, as CompletableFuture.supplyAsync does with that pool on JDK 21: with parallelism 0 the pool
         * starts no worker, and a call queued there would never run. On JDK 25, CompletableFuture raises the common
         * pool's parallelism from 0 to 2 when its class is initialized, so a machine built after that runs its calls
         * on the pool.
         */
        public Builder<E, S, T> asyncExecutor(Executor executor) {
            requireUnused();
            Objects.requireNonNull(executor, "executor");
            this.executor = Optional.of(executor);
            return this;
        }

        /**
         * The clock of this machine, {@link InstantSource#system()} by default. The {@code now()} of a guard's or an
         * action's context reads it once per request: the first time a context of a root call this machine starts, or
         * of a check of it, asks, and every later {@code now()} of the same call answers that same instant, in the
         * steps it cascades to and the exits its steps run, whatever clock their own machines were built with, and in
         * the checks its guards start. A check of its own, a choice check for all its candidates, a watch reaction and
         * each automatic attempt read it again. A call that never asks reads no clock. Anything but an Error that the
         * clock throws, and a null instant, refused with a NullPointerException, is thrown by {@code now()} to the
         * guard or the action that asked, which then fails as it does when it throws that itself. A machine that
         * records its trail, as {@link #recordTrail()} says, reads its trail on this clock too. A test can pass a
         * clock it controls, such as a {@link java.time.Clock}.
         */
        public Builder<E, S, T> clock(InstantSource clock) {
            requireUnused();
            Objects.requireNonNull(clock, "clock");
            this.clock = clock;
            return this;
        }

        /**
         * Records the trail of every root call this machine starts, on the clock {@link #clock(InstantSource)} gives:
         * the flow the call hands out, in its outcome or in its failure, lists in {@code trail()} each hop and each
         * sub-machine start the call took, each at the instant that clock read right after the call took it, then the
         * rejection or the failure that ended the call, at the instant it ended. The root machine decides for the
         * whole call, as it does with asyncTimeout: the hops of the peers it cascades to and of the exits its steps
         * run are recorded on its clock whatever those machines declare, and a call that a machine without a trail
         * starts records nothing, even when it cascades into one with a trail. A watch reaction is a root call of its
         * own, decided by its own machine, and so is an automatic attempt. A call that records its trail creates its
         * flow when its step starts, so it hands out its flow, with the root entity and the trail, even when none of
         * its steps or hooks wrote to it; an ignored outcome hands out the empty flow: a reevaluation that selects no
         * edge and an advance whose state has no automatic edge run no step, and an advance whose automatic edges were
         * all refused, or a choice whose candidates were all refused, wrote nothing. The clock is read on the thread
         * running the call, once per entry the call appends, an entry a rollback later drops included, so a clock
         * that advances on each read leaves a gap for each dropped entry; these reads are the trail's own, apart from
         * the one instant {@code now()} answers. Anything but an Error that the clock throws, a checked exception
         * included, fails the call as what an identity function throws does, an InterruptedException interrupting the
         * thread again: the entry it could not mark is left out of the trail. When it throws while the call reads the
         * instant of the Failed entry that ends a failed call, whatever failed the call, the call's
         * {@code CallFailedException} carries what it threw as suppressed, unless it threw that very exception, and
         * its trail ends without that entry; an InterruptedException suppressed there interrupts the thread again, and
         * an Error propagates. A clock that answers null counts as one that throws a NullPointerException. A machine
         * that does not call this keeps no mark.
         */
        public Builder<E, S, T> recordTrail() {
            requireUnused();
            this.trail = true;
            return this;
        }

        /** The facade type that identifies this machine in {@code peer(Class)} and {@code cascade(Class, ...)}. */
        public Builder<E, S, T> as(Class<? extends Machine<E, S, T>> facade) {
            requireUnused();
            Objects.requireNonNull(facade, "facade");
            if (this.facade.isPresent()) {
                throw new IllegalStateException(
                        Subject.of(key()) + " already declares as(" + this.facade.get().getSimpleName() + ")");
            }
            this.facade = Optional.of(facade);
            return this;
        }

        /**
         * Standalone machine: a registry of one, built by the same code as {@link MachineRegistry.Builder#build()},
         * but with no observer, since only {@link MachineRegistry.Builder#observer} adds one. Its own facade from
         * {@code as(...)} and its own key are the only peers it reaches, with reference identity if none was
         * declared. Its watches react after each commit, and a watch on any other machine is refused here. So is a
         * definition that binds another machine as a sub-machine, since that machine is not in its registry. That
         * registry is internal and unreachable, so nothing can close it: when no {@code asyncExecutor} was given, its
         * default executor is never closed.
         */
        public StateMachine<E, S, T> build() {
            return MachineRegistry.standalone(this);
        }

        MachineKey<E, S, T> key() { return definition.key(); }

        boolean hasIdentity() { return identity.isPresent(); }

        boolean hasAsyncTimeout() { return asyncTimeout.isPresent(); }

        /**
         * Every check that building the machine needs, without consuming the builder, so that a failed build can be
         * retried, and the reads of the definition that building the machine needs, kept as a {@link Read}: its key,
         * its automaticChain, the sub-machine and the watch of each state, each read once. A read that throws fails the
         * build with what it threw, and a null automaticChain with a NullPointerException; either leaves the builder
         * as it was.
         */
        void validate() {
            requireUnused();
            if (getter.isEmpty() || setter.isEmpty()) {
                throw new IllegalStateException(Subject.of(key()) + " does not declare state(getter, setter)");
            }
            if (definition.hasAsync() && asyncTimeout.isEmpty()) {
                throw new IllegalStateException(describeMissingTimeout(Optional.empty()));
            }
            MachineKey<E, S, T> key = definition.key();
            boolean onAdvanceOnly = automaticChainOf(definition) == AutomaticChain.ON_ADVANCE;
            boolean bindsSubmachines = false;
            List<WatchSpec<E, S, T, ?, ?, ?>> watches = new ArrayList<>();
            for (S state : key.states().getEnumConstants()) {
                bindsSubmachines |= definition.submachine(state).isPresent();
                definition.watch(state).ifPresent(watches::add);
            }
            read = Optional.of(new Read<>(key, onAdvanceOnly, bindsSubmachines, watches));
        }

        /**
         * Refuses this builder for lack of an asyncTimeout, which its machine needs: for its own asynchronous edges or,
         * when there is one, for the edge {@code implicit}.
         */
        String describeMissingTimeout(Optional<ImplicitAsyncEdges.ImplicitEdge<?, ?, ?>> implicit) {
            return Subject.of(key()) + (implicit.isPresent()
                    ? " can run the asynchronous edge " + implicit.get().describe() + " implicitly"
                    : " has asynchronous transitions") + " and does not declare asyncTimeout(...)";
        }

        /** The key that {@link #validate} read, which the registry uses once its build consumed a builder. */
        MachineKey<E, S, T> validatedKey() { return read.orElseThrow().key(); }

        /**
         * Refuses a watch that {@link #validate} read whose peer is not among {@code keys}, the machines being
         * assembled; for a standalone machine, that is itself.
         */
        void checkWatchPeers(Set<MachineKey<?, ?, ?>> keys) {
            for (WatchSpec<E, S, T, ?, ?, ?> watch : read.orElseThrow().watches()) {
                if (!keys.contains(watch.peer())) {
                    throw new IllegalStateException(Subject.of(StateMember.WATCH, validatedKey(), watch.state())
                            + " points to " + Messages.describeUnregistered(watch.peer()));
                }
            }
        }

        /**
         * What {@code definition} answers for {@link GraphDefinition#automaticChain()}; what that throws propagates,
         * and a null answer throws NullPointerException. Read once per build, as the builder validates, and never by a
         * call; the machine gets whether that answer is ON_ADVANCE.
         */
        private static AutomaticChain automaticChainOf(GraphDefinition<?, ?, ?> definition) {
            AutomaticChain chain = definition.automaticChain();
            if (chain == null) {
                throw new NullPointerException(Subject.automaticChainOf(definition.key()).describeNull());
            }
            return chain;
        }

        /**
         * Consumes the builder and builds its machine from what {@link #validate} read, reading nothing of the
         * definition: {@code bindingsAsChild} are the bindings in which the machine is the child, as the registry
         * indexed them.
         */
        DefaultStateMachine<E, S, T> build(MachineRegistry registry,
                                           List<SubmachineBinding<?, ?, ?, ?, ?, ?>> bindingsAsChild) {
            Read<E, S, T> validated = read.orElseThrow();
            used = true;
            boolean owns = executor.isEmpty();
            Executor resolved = executor.isPresent() ? Submit.screen(executor.get())
                    : Executors.newVirtualThreadPerTaskExecutor();
            return new DefaultStateMachine<>(definition, validated, getter.get(), setter.get(), identity, asyncTimeout,
                    resolved, owns, registry, bindingsAsChild, trail ? Optional.of(clock) : Optional.empty(), clock);
        }

        private void requireUnused() {
            if (used) {
                throw new IllegalStateException("the builder for " + validatedKey() + " was already used");
            }
        }
    }
}
