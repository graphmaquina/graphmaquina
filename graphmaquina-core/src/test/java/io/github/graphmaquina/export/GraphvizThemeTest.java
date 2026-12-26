package io.github.graphmaquina.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The colors of a Graphviz drawing: the default palette, one wither per role that changes that role alone, and the
 * refusal of anything but a hex color.
 */
class GraphvizThemeTest {

    private static final Color CHANGED = new Color("#0a0b0c");

    /** Each role: its name, its accessor and its wither. */
    private record Role(String name, Function<GraphvizTheme, Color> get,
                        BiFunction<GraphvizTheme, Color, GraphvizTheme> with) {

        @Override
        public String toString() {
            return name;
        }
    }

    private static Stream<Role> roles() {
        return Stream.of(
                new Role("canvas", GraphvizTheme::canvas, GraphvizTheme::withCanvas),
                new Role("ink", GraphvizTheme::ink, GraphvizTheme::withInk),
                new Role("muted", GraphvizTheme::muted, GraphvizTheme::withMuted),
                new Role("stateFill", GraphvizTheme::stateFill, GraphvizTheme::withStateFill),
                new Role("automatic", GraphvizTheme::automatic, GraphvizTheme::withAutomatic),
                new Role("clusterFill", GraphvizTheme::clusterFill, GraphvizTheme::withClusterFill),
                new Role("clusterBorder", GraphvizTheme::clusterBorder, GraphvizTheme::withClusterBorder),
                new Role("watch", GraphvizTheme::watch, GraphvizTheme::withWatch),
                new Role("watchFill", GraphvizTheme::watchFill, GraphvizTheme::withWatchFill));
    }

    @Test
    void defaultsAreTheSitePalette() {
        assertEquals(new GraphvizTheme(new Color("#ffffff"), new Color("#1b1f3a"), new Color("#4f5677"),
                new Color("#ffffff"), new Color("#2457d6"), new Color("#f5f6fb"), new Color("#d4d8ea"),
                new Color("#a85a00"), new Color("#fff6e5")), GraphvizTheme.defaults());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("roles")
    void aWitherChangesItsRoleAlone(Role role) {
        GraphvizTheme defaults = GraphvizTheme.defaults();
        GraphvizTheme changed = role.with().apply(defaults, CHANGED);
        assertEquals(CHANGED, role.get().apply(changed));
        roles().filter((Role other) -> !other.name().equals(role.name()))
                .forEach((Role other) -> assertEquals(other.get().apply(defaults), other.get().apply(changed),
                        other.name()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("roles")
    void aWitherRefusesNull(Role role) {
        assertThrows(NullPointerException.class, () -> role.with().apply(GraphvizTheme.defaults(), null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"#AABBCC", "#aabbcc", "#00000000", "#FfEe0080"})
    void hexColorsWithOrWithoutAlphaAreAccepted(String color) {
        assertEquals(color, new Color(color).toString());
    }

    static Stream<Arguments> refusedColors() {
        return Stream.of("", "red", "ffffff", "#fff", "#fffffff", "#ggggggg", "#ffffff ", " #ffffff",
                "#ffffff\n", "#1234567890").map(Arguments::of);
    }

    @ParameterizedTest
    @MethodSource("refusedColors")
    void anythingButAHexColorIsRefusedAndQuoted(String text) {
        assertEquals("a color must be #RRGGBB or #RRGGBBAA: \"" + text + "\"",
                assertThrows(IllegalArgumentException.class, () -> new Color(text)).getMessage());
    }

    @Test
    void aColorRefusesNull() {
        assertThrows(NullPointerException.class, () -> new Color(null));
    }
}
