package io.github.graphmaquina.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.Month;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The default methods of {@link PeerView} over a view backed by a map, and the {@code allIn}, {@code anyIn} and
 * {@code noneIn} conditions that delegate to them.
 */
class PeerViewDefaultsTest {

    /** A peer in MONDAY and a peer in FRIDAY. */
    private static final String ON_MONDAY = "a";
    private static final String ON_FRIDAY = "c";

    private static PeerView<String, DayOfWeek, Month> view(Map<String, DayOfWeek> states) {
        return new PeerView<>() {
            @Override public MachineKey<String, DayOfWeek, Month> key() {
                return MachineKey.of(String.class, DayOfWeek.class, Month.class);
            }

            @Override public DayOfWeek stateOf(String peer) { return states.get(peer); }
        };
    }

    @Test
    void allInIsFalseOnEmptyAndTrueOnlyWhenAllMatch() {
        PeerView<String, DayOfWeek, Month> view =
                view(Map.of(ON_MONDAY, DayOfWeek.MONDAY, "b", DayOfWeek.MONDAY, ON_FRIDAY, DayOfWeek.FRIDAY));
        assertFalse(view.allIn(List.of(), DayOfWeek.MONDAY));
        assertTrue(view.allIn(List.of(ON_MONDAY, "b"), DayOfWeek.MONDAY));
        assertFalse(view.allIn(List.of(ON_MONDAY, ON_FRIDAY), DayOfWeek.MONDAY));
    }

    @Test
    void anyInAndNoneIn() {
        PeerView<String, DayOfWeek, Month> view =
                view(Map.of(ON_MONDAY, DayOfWeek.MONDAY, ON_FRIDAY, DayOfWeek.FRIDAY));
        assertTrue(view.anyIn(List.of(ON_MONDAY, ON_FRIDAY), DayOfWeek.FRIDAY));
        assertFalse(view.anyIn(List.of(ON_MONDAY), DayOfWeek.FRIDAY));
        assertTrue(view.noneIn(List.of(), DayOfWeek.FRIDAY));
        assertTrue(view.noneIn(List.of(ON_MONDAY), DayOfWeek.FRIDAY));
        assertFalse(view.noneIn(List.of(ON_MONDAY, ON_FRIDAY), DayOfWeek.FRIDAY));
    }

    @Test
    void conditionsDelegateToTheView() {
        PeerView<String, DayOfWeek, Month> view = view(Map.of(ON_MONDAY, DayOfWeek.MONDAY));
        NamedCondition<Object, String, DayOfWeek, Month> all = WatchCondition.allIn(DayOfWeek.MONDAY);
        assertTrue(all.condition().test(new Object(), List.of(ON_MONDAY), view));
        NamedCondition<Object, String, DayOfWeek, Month> none = WatchCondition.noneIn(DayOfWeek.MONDAY);
        assertFalse(none.condition().test(new Object(), List.of(ON_MONDAY), view));
    }

    @Test
    void theAnyInAndNoneInConditionsAnswerBothWays() {
        PeerView<String, DayOfWeek, Month> view =
                view(Map.of(ON_MONDAY, DayOfWeek.MONDAY, ON_FRIDAY, DayOfWeek.FRIDAY));
        NamedCondition<Object, String, DayOfWeek, Month> any = WatchCondition.anyIn(DayOfWeek.FRIDAY);
        assertTrue(any.condition().test(new Object(), List.of(ON_MONDAY, ON_FRIDAY), view));
        assertFalse(any.condition().test(new Object(), List.of(ON_MONDAY), view));
        NamedCondition<Object, String, DayOfWeek, Month> none = WatchCondition.noneIn(DayOfWeek.FRIDAY);
        assertTrue(none.condition().test(new Object(), List.of(ON_MONDAY), view));
        assertFalse(none.condition().test(new Object(), List.of(ON_MONDAY, ON_FRIDAY), view));
    }
}
