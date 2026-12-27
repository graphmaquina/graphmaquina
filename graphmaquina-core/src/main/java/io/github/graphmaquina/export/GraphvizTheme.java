package io.github.graphmaquina.export;

import lombok.NonNull;

/**
 * The colors {@link GraphvizExporter} draws with, by role. Start from {@link #defaults()} and change the roles
 * you need with their {@code with} methods, each of which returns a copy with that one role changed:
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
public record GraphvizTheme(@NonNull Color canvas, @NonNull Color ink, @NonNull Color muted,
                            @NonNull Color stateFill, @NonNull Color automatic, @NonNull Color clusterFill,
                            @NonNull Color clusterBorder, @NonNull Color watch, @NonNull Color watchFill) {

    private static final Color WHITE = new Color("#ffffff");

    private static final GraphvizTheme DEFAULTS = new GraphvizTheme(WHITE, new Color("#1b1f3a"),
            new Color("#4f5677"), WHITE, new Color("#2457d6"), new Color("#f5f6fb"),
            new Color("#d4d8ea"), new Color("#a85a00"), new Color("#fff6e5"));

    /** The light palette of graphmaquina.dev: indigo ink on white, blue automatic edges, amber watches. */
    public static GraphvizTheme defaults() {
        return DEFAULTS;
    }

    public GraphvizTheme withCanvas(Color canvas) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withInk(Color ink) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withMuted(Color muted) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withStateFill(Color stateFill) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withAutomatic(Color automatic) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withClusterFill(Color clusterFill) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withClusterBorder(Color clusterBorder) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withWatch(Color watch) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }

    public GraphvizTheme withWatchFill(Color watchFill) {
        return new GraphvizTheme(canvas, ink, muted, stateFill, automatic, clusterFill, clusterBorder, watch,
                watchFill);
    }
}
