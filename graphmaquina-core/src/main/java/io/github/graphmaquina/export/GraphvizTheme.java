package io.github.graphmaquina.export;

import lombok.NonNull;
import lombok.With;

/**
 * The colors {@link GraphvizExporter} draws with, by role. Start from {@link #defaults()} and change the roles
 * you need with their {@code with} methods, each of which returns the theme with that one role changed:
 *
 * <pre>{@code
 * GraphvizTheme green = GraphvizTheme.defaults()
 *         .withInk(new Color("#0b3d2e")).withAutomatic(new Color("#087a62"));
 * }</pre>
 *
 * <p>The defaults are the light palette of graphmaquina.dev. Fonts, sizes and spacing are not part of a theme.
 *
 * @param canvas the background
 * @param ink state names and outlines, the initial dot, the fill of terminal states, edge identifiers and titles
 * @param muted the arrows of edges that are not automatic and the initial arrow, the text under an edge identifier,
 *     and the child machine in a sub-machine's title
 * @param stateFill the body of a state that is not terminal, and the names written on terminal states
 * @param automatic the arrow and identifier of an automatic edge
 * @param clusterFill the body of the region that holds a sub-machine
 * @param clusterBorder the outline of that region
 * @param watch the outline and text of a watch note, and its dashed line
 * @param watchFill the body of a watch note
 */
@With
public record GraphvizTheme(
        /** -- WITH --
         * @return this theme with another background */
        @NonNull Color canvas,
        /** -- WITH --
         * @return this theme with another ink */
        @NonNull Color ink,
        /** -- WITH --
         * @return this theme with another muted color */
        @NonNull Color muted,
        /** -- WITH --
         * @return this theme with another fill of states */
        @NonNull Color stateFill,
        /** -- WITH --
         * @return this theme with another color of automatic edges */
        @NonNull Color automatic,
        /** -- WITH --
         * @return this theme with another fill of sub-machine regions */
        @NonNull Color clusterFill,
        /** -- WITH --
         * @return this theme with another outline of sub-machine regions */
        @NonNull Color clusterBorder,
        /** -- WITH --
         * @return this theme with another color of watch notes */
        @NonNull Color watch,
        /** -- WITH --
         * @return this theme with another fill of watch notes */
        @NonNull Color watchFill) {

    private static final Color WHITE = new Color("#ffffff");

    private static final GraphvizTheme DEFAULTS = new GraphvizTheme(WHITE, new Color("#1b1f3a"),
            new Color("#4f5677"), WHITE, new Color("#2457d6"), new Color("#f5f6fb"),
            new Color("#d4d8ea"), new Color("#a85a00"), new Color("#fff6e5"));

    /** The light palette of graphmaquina.dev: indigo ink on white, blue automatic edges, amber watches. */
    public static GraphvizTheme defaults() {
        return DEFAULTS;
    }
}
