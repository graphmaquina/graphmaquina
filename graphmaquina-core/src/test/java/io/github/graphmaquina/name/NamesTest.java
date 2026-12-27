package io.github.graphmaquina.name;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** What the names promise: the text alone in {@code toString()}, the order of states, and what each refuses. */
class NamesTest {

    private enum Light {
        RED;

        @Override
        public String toString() {
            return "a red light";
        }
    }

    private static final String TEXT = "pay now";
    private static final List<Function<String, ? extends CallbackName>> CALLBACKS =
            List.of(ActionName::new, GuardName::new, HookName::new, ConditionName::new);
    private static final List<Function<String, ?>> OTHERS =
            List.of(StateName::new, TransitionName::new, MachineName::new);

    @Test
    void everyNamePrintsItsTextAlone() {
        for (Function<String, ? extends CallbackName> named : CALLBACKS) {
            assertEquals(TEXT, named.apply(TEXT).toString());
            assertEquals(TEXT, named.apply(TEXT).value());
        }
        for (Function<String, ?> named : OTHERS) {
            assertEquals(TEXT, named.apply(TEXT).toString());
        }
    }

    @Test
    void aNameOfOneKindNeverEqualsOneOfAnother() {
        String callback = "paid";
        assertEquals(new GuardName(callback), new GuardName(callback));
        assertNotEquals(new GuardName(callback), new ActionName(callback));
        String constant = "PAID";
        assertNotEquals(new StateName(constant), new TransitionName(constant));
    }

    @Test
    void statesFollowTheOrderOfTheirNames() {
        StateName a = new StateName("A");
        StateName b2 = new StateName("B2");
        StateName b10 = new StateName("B10");
        assertEquals(List.of(a, b10, b2), Stream.of(b2, a, b10).sorted().toList());
    }

    @Test
    void theNameOfAConstantIsItsNameWhateverItsToStringSays() {
        assertEquals("RED", StateName.of(Light.RED).value());
        assertEquals("RED", TransitionName.of(Light.RED).value());
        assertEquals("allIn RED", ConditionName.allIn(Light.RED).value());
        assertEquals("anyIn RED", ConditionName.anyIn(Light.RED).value());
        assertEquals("noneIn RED", ConditionName.noneIn(Light.RED).value());
    }

    @Test
    void aCallbackRefusesABlankNameAndEveryNameRefusesNull() {
        for (Function<String, ? extends CallbackName> named : CALLBACKS) {
            assertEquals("name must not be blank",
                    assertThrows(IllegalArgumentException.class, () -> named.apply(" ")).getMessage());
            assertThrows(NullPointerException.class, () -> named.apply(null));
        }
        for (Function<String, ?> named : OTHERS) {
            assertThrows(NullPointerException.class, () -> named.apply(null));
        }
    }
}
