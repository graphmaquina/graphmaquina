package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.SharedTexts.ENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.WHY;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.name.ConditionName;
import java.time.DayOfWeek;
import java.time.Month;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Public API values refuse a null component or argument with a NullPointerException whose message starts with the
 * name of the parameter.
 */
class NullBoundariesTest {

    /** The names of the parameters that several of these types have. */
    private static final String FROM = "from";
    private static final String STATE = "state";
    private static final String TRANSITION = "transition";

    /** A reason, where any one does. */
    private static final RejectionReason REASON = EngineReason.of(WHY);

    static Stream<Arguments> entries() {
        return Stream.of(
                Arguments.of(FROM, (Executable) () ->
                        new TransitionSpec<String, DayOfWeek, Month>(null, Month.JANUARY,
                        DayOfWeek.MONDAY, Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty(),
                        Optional.empty())),
                Arguments.of(TRANSITION, (Executable) () ->
                        new TransitionSpec<String, DayOfWeek, Month>(DayOfWeek.MONDAY,
                        null, DayOfWeek.MONDAY, Optional.empty(), List.of(), Optional.empty(), List.of(),
                        Optional.empty(), Optional.empty())),
                Arguments.of("guards", (Executable) () -> new TransitionSpec<String, DayOfWeek, Month>(DayOfWeek.MONDAY,
                        Month.JANUARY, DayOfWeek.MONDAY, Optional.empty(), null, Optional.empty(), List.of(),
                        Optional.empty(), Optional.empty())),
                Arguments.of("afterCommit", (Executable) () ->
                        new TransitionSpec<String, DayOfWeek, Month>(DayOfWeek.MONDAY,
                        Month.JANUARY, DayOfWeek.TUESDAY, Optional.empty(), List.of(), Optional.empty(), List.of(),
                        Optional.empty(), null)),
                Arguments.of(FROM, (Executable) () -> new TransitionKey<DayOfWeek, Month>(null, Month.JANUARY)),
                Arguments.of(STATE, (Executable) () -> new StatePolicy<DayOfWeek, Month>(null, REASON, Map.of())),
                Arguments.of("otherwise", (Executable) () ->
                        new StatePolicy<DayOfWeek, Month>(DayOfWeek.MONDAY, null, Map.of())),
                Arguments.of(TRANSITION, (Executable) () -> new StatePolicy<DayOfWeek, Month>(DayOfWeek.MONDAY, REASON,
                        Map.of()).reasonFor(null)),
                Arguments.of("condition", (Executable) () ->
                        new WatchRule<String, DayOfWeek, Month, String, DayOfWeek, Month>(null, Month.JANUARY)),
                Arguments.of(TRANSITION, (Executable) () ->
                        new WatchRule<String, DayOfWeek, Month, String, DayOfWeek, Month>(
                        new NamedCondition<>(new ConditionName("c"), (String e, Collection<? extends String> peers,
                                PeerView<String, DayOfWeek, Month> v) -> true), null)),
                Arguments.of("peer", (Executable) () ->
                        new WatchSpec<String, DayOfWeek, Month, String, DayOfWeek, Month>(
                        DayOfWeek.MONDAY, null, (String e) -> List.of(), (String p) -> Optional.empty(), List.of())),
                Arguments.of("entity", (Executable) () ->
                        new Outcome.Ignored<String, DayOfWeek, Month>(null, DayOfWeek.MONDAY, IgnoreReason.NO_WATCH)),
                Arguments.of("reason", (Executable) () ->
                        new Outcome.Ignored<String, DayOfWeek, Month>(ENTITY, DayOfWeek.MONDAY, null)),
                Arguments.of("rejections", (Executable) () ->
                        new Outcome.Ignored<String, DayOfWeek, Month>(ENTITY, DayOfWeek.MONDAY, IgnoreReason.NO_WATCH,
                                null)),
                Arguments.of("records", (Executable) () -> new Outcome.Applied<String, DayOfWeek, Month>(ENTITY,
                        DayOfWeek.MONDAY, Month.JANUARY, DayOfWeek.MONDAY, null, List.of())),
                Arguments.of("key", (Executable) () -> new ActionRecord(null, ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                        DayOfWeek.MONDAY, CallbackNames.ACTION, 0, ActionStatus.OK)),
                Arguments.of(STATE, (Executable) () -> WatchCondition.<String, String, DayOfWeek, Month>allIn(null)),
                Arguments.of("name", (Executable) () -> new NamedCondition<String, String, DayOfWeek, Month>(null,
                        (String e, Collection<? extends String> peers, PeerView<String, DayOfWeek, Month> v) -> true)),
                Arguments.of("hook", (Executable) () ->
                        new HookRef<String, DayOfWeek, Month>(CallbackNames.HOOK, null)),
                Arguments.of("transitions", (Executable) () -> MachineKey.of(String.class, DayOfWeek.class, null)));
    }

    @ParameterizedTest
    @MethodSource("entries")
    void rejectsNullWithParameterName(String parameterText, Executable call) {
        NullPointerException error = assertThrows(NullPointerException.class, call);
        assertTrue(error.getMessage().startsWith(parameterText), error.getMessage());
    }
}
