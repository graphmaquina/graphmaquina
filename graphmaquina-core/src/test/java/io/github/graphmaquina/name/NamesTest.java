package io.github.graphmaquina.name;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** What the names promise: the text alone in {@code toString()}, its order, and what each refuses. */
class NamesTest {

    private enum Light {
        RED;

        @Override
        public String toString() {
            return "a red light";
        }
    }

    private static final List<Function<String, ? extends CallbackName>> CALLBACKS =
            List.of(ActionName::new, GuardName::new, HookName::new, ConditionName::new);
    private static final List<Function<String, ?>> OTHERS =
            List.of(StateName::new, TransitionName::new, MachineName::new);

    @Test
    void everyNamePrintsItsTextAlone() {
        for (Function<String, ? extends CallbackName> named : CALLBACKS) {
            assertEquals("pay now", named.apply("pay now").toString());
            assertEquals("pay now", named.apply("pay now").value());
        }
        for (Function<String, ?> named : OTHERS) {
            assertEquals("pay now", named.apply("pay now").toString());
        }
    }

    @Test
    void aNameOfOneKindNeverEqualsOneOfAnother() {
        assertEquals(new GuardName("paid"), new GuardName("paid"));
        assertNotEquals(new GuardName("paid"), new ActionName("paid"));
        assertNotEquals(new StateName("PAID"), new TransitionName("PAID"));
    }

    @Test
    void namesFollowTheOrderOfTheirTexts() {
        assertEquals(List.of(new StateName("A"), new StateName("B10"), new StateName("B2")),
                List.of(new StateName("B2"), new StateName("A"), new StateName("B10")).stream().sorted().toList());
        assertEquals(-1, Integer.signum(new TransitionName("A").compareTo(new TransitionName("B"))));
        assertEquals(-1, Integer.signum(new MachineName("A").compareTo(new MachineName("B"))));
        assertEquals(-1, Integer.signum(new ActionName("A").compareTo(new ActionName("B"))));
        assertEquals(-1, Integer.signum(new GuardName("A").compareTo(new GuardName("B"))));
        assertEquals(-1, Integer.signum(new HookName("A").compareTo(new HookName("B"))));
        assertEquals(-1, Integer.signum(new ConditionName("A").compareTo(new ConditionName("B"))));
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
