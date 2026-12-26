package io.github.graphmaquina.export;

import java.util.regex.Pattern;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * The colors {@link GraphvizExporter} draws with, by role. Each color is a hex {@code #RRGGBB} or {@code #RRGGBBAA}
 * value, in either case; an alpha of {@code 00} makes a role transparent. Start from {@link #defaults()} and change
 * the roles you need with their {@code with} methods, each of which returns a copy with that one role changed:
 *
 * <pre>{@code
 * GraphvizTheme green = GraphvizTheme.defaults().withInk("#0b3d2e").withAutomatic("#087a62");
 * }</pre>
 *
 * <p>The defaults are the light palette of graphmaquina.dev. Fonts, sizes and spacing are not part of a theme.
 *
 * @param canvasText the background
 * @param inkText state names and outlines, the initial dot, the fill of terminal states, edge identifiers and titles
 * @param mutedText the arrows of edges that are not automatic and the initial arrow, the text under an edge
 *     identifier, and the child machine in a sub-machine's title
 * @param stateFillText the body of a state that is not terminal, and the names written on terminal states
 * @param automaticText the arrow and identifier of an automatic edge
 * @param clusterFillText the body of the region that holds a sub-machine
 * @param clusterBorderText the outline of that region
 * @param watchText the outline and text of a watch note, and its dashed line
 * @param watchFillText the body of a watch note
 */
public record GraphvizTheme(@NonNull String canvasText, @NonNull String inkText, @NonNull String mutedText,
                            @NonNull String stateFillText, @NonNull String automaticText,
                            @NonNull String clusterFillText, @NonNull String clusterBorderText,
                            @NonNull String watchText, @NonNull String watchFillText) {

    /** What a color is drawn on, in the word the refusal of a text that is no color uses. */
    @RequiredArgsConstructor
    private enum Role {
        CANVAS("canvas"),
        INK("ink"),
        MUTED("muted"),
        STATE_FILL("stateFill"),
        AUTOMATIC("automatic"),
        CLUSTER_FILL("clusterFill"),
        CLUSTER_BORDER("clusterBorder"),
        WATCH("watch"),
        WATCH_FILL("watchFill");

        private final String description;
    }

    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?");

    private static final GraphvizTheme DEFAULTS = new GraphvizTheme("#ffffff", "#1b1f3a", "#4f5677", "#ffffff",
            "#2457d6", "#f5f6fb", "#d4d8ea", "#a85a00", "#fff6e5");

    /**
     * Checks every role, in declaration order.
     *
     * @throws IllegalArgumentException naming the first role whose color is not {@code #RRGGBB} or {@code #RRGGBBAA}
     */
    public GraphvizTheme {
        requireColor(Role.CANVAS, canvasText);
        requireColor(Role.INK, inkText);
        requireColor(Role.MUTED, mutedText);
        requireColor(Role.STATE_FILL, stateFillText);
        requireColor(Role.AUTOMATIC, automaticText);
        requireColor(Role.CLUSTER_FILL, clusterFillText);
        requireColor(Role.CLUSTER_BORDER, clusterBorderText);
        requireColor(Role.WATCH, watchText);
        requireColor(Role.WATCH_FILL, watchFillText);
    }

    /** The light palette of graphmaquina.dev: indigo ink on white, blue automatic edges, amber watches. */
    public static GraphvizTheme defaults() {
        return DEFAULTS;
    }

    public GraphvizTheme withCanvas(String colorText) {
        return new GraphvizTheme(colorText, inkText, mutedText, stateFillText, automaticText,
                clusterFillText, clusterBorderText, watchText, watchFillText);
    }

    public GraphvizTheme withInk(String colorText) {
        return new GraphvizTheme(canvasText, colorText, mutedText, stateFillText, automaticText,
                clusterFillText, clusterBorderText, watchText, watchFillText);
    }

    public GraphvizTheme withMuted(String colorText) {
        return new GraphvizTheme(canvasText, inkText, colorText, stateFillText, automaticText,
                clusterFillText, clusterBorderText, watchText, watchFillText);
    }

    public GraphvizTheme withStateFill(String colorText) {
        return new GraphvizTheme(canvasText, inkText, mutedText, colorText, automaticText,
                clusterFillText, clusterBorderText, watchText, watchFillText);
    }

    public GraphvizTheme withAutomatic(String colorText) {
        return new GraphvizTheme(canvasText, inkText, mutedText, stateFillText, colorText,
                clusterFillText, clusterBorderText, watchText, watchFillText);
    }

    public GraphvizTheme withClusterFill(String colorText) {
        return new GraphvizTheme(canvasText, inkText, mutedText, stateFillText, automaticText,
                colorText, clusterBorderText, watchText, watchFillText);
    }

    public GraphvizTheme withClusterBorder(String colorText) {
        return new GraphvizTheme(canvasText, inkText, mutedText, stateFillText, automaticText,
                clusterFillText, colorText, watchText, watchFillText);
    }

    public GraphvizTheme withWatch(String colorText) {
        return new GraphvizTheme(canvasText, inkText, mutedText, stateFillText, automaticText,
                clusterFillText, clusterBorderText, colorText, watchFillText);
    }

    public GraphvizTheme withWatchFill(String colorText) {
        return new GraphvizTheme(canvasText, inkText, mutedText, stateFillText, automaticText,
                clusterFillText, clusterBorderText, watchText, colorText);
    }

    private static void requireColor(Role role, String colorText) {
        if (!COLOR.matcher(colorText).matches()) {
            throw new IllegalArgumentException(
                    role.description + " must be a #RRGGBB or #RRGGBBAA color: \"" + colorText + "\"");
        }
    }
}
