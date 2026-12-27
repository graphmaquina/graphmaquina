package io.github.graphmaquina.export;

import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.NonNull;

/**
 * Renders a {@link GraphView} as Graphviz DOT text with deterministic ordering and LF line endings, drawn with the
 * colors of a {@link GraphvizTheme}; {@link #render(GraphView)} uses {@link GraphvizTheme#defaults()}. Export
 * requires no Graphviz installation; use Graphviz separately to render DOT as an image.
 *
 * <p>The text opens with three default statements. {@code graph} lays the drawing out left to right and titles it
 * with the view's name in bold at the top left. {@code node} draws states as rounded boxes, and {@code edge} draws
 * arrows. Together they set the font {@code Helvetica}, the sizes and spacing, and the common colors. Each node or
 * edge then carries only what sets it apart. State names are escaped labels on internal node IDs. A terminal state is
 * drawn as the reverse of the others, filled with the theme's {@code ink} and written in its {@code stateFill} color,
 * with a double outline. The initial state has an incoming arrow from a solid dot, and each watch is a note in the
 * theme's watch colors joined to its state by a dashed line. Only declared edges are drawn; a rejection policy is a
 * tooltip on its node, never an arrow.
 *
 * <p>An edge's label is an HTML-like label: its identifier in bold on the first line, then one line per part, in
 * the theme's {@code muted} color: {@code [gate]} when the edge is a gate, {@code [external]} when it is external,
 * {@code [auto]} when the edge is automatic, or {@code [auto n]} when its state
 * declares an order among two or more automatic edges, with {@code n} counted from 1 in that order, then its
 * action, {@code [async]}, {@code [if <guards>]}, one {@code [recover <kind> -> <transition>]} per recovery rule in
 * declaration order, {@code [onFailure <transition>]} and {@code [watches <rules>]}. The parts the edge does not
 * have are left out. A route that continues the chain of automatic attempts ends its part with {@code continues},
 * as in {@code [recover <kind> -> <transition> continues]} and {@code [onFailure <transition> continues]}. A rule's
 * kind is its binary name without the package, such as {@code PublicationFailures$Unavailable}. The throwable types
 * of failsOn and of the rules are not drawn, and a rule adds no arrow and no node. An automatic edge's arrow and
 * identifier take the theme's {@code automatic} color. A gate's arrow is dotted and an external edge's dashed, in the
 * colors of any other edge. In an HTML-like label, {@code &}, {@code <}, {@code >} and
 * {@code "} are written as entities, a line break starts a new left-aligned line, a tab becomes a space, and a
 * character that XML forbids, such as a control character, is drawn as U+FFFD; an empty title, state or identifier
 * is left out rather than drawn in bold, which Graphviz refuses. Every other text is a quoted string with
 * backslashes, quotes and line breaks escaped.
 *
 * <p>A state that holds a sub-machine is drawn as a cluster instead of a node: a rounded region in the theme's
 * {@code clusterFill} and {@code clusterBorder}, titled with the state in bold followed by {@code : <child>} in the
 * {@code muted} color, after the child's view name, with the state's policy as its tooltip. The cluster holds an
 * invisible anchor and the child's own graph, its initial arrow, edges, watches and sub-machines included, whose IDs
 * carry the prefix {@code s<j>_}, where {@code j} counts the bound states of the view in node order, and one more
 * such prefix per level of nesting. An edge into the state points at the child's initial state, or, when that state
 * holds a sub-machine too, at that one's initial state, and so on down; an exit, an edge whose identifier the
 * binding maps a terminal state of the child to, is drawn once from each such terminal state; any other edge
 * leaving the state, and the state's watch note, start at the anchor. Arrows entering a cluster use {@code lhead};
 * edges leaving an anchor and its watch connections use {@code ltail}. An exit starts at the selected terminal
 * without clipping at its source cluster. Arrows whose ends lie in the same cluster omit clipping. The
 * {@code compound=true} attribute enables cluster clipping; a view without sub-machines has no cluster and no
 * {@code compound} attribute.
 */
public final class GraphvizExporter {

    /** The attributes that take a color, each named as its constant in lower case. */
    private enum Paint {
        BGCOLOR,
        COLOR,
        FILLCOLOR,
        FONTCOLOR;

        /** {@code <attribute>="<color>"}. */
        String render(Color color) {
            return name().toLowerCase(Locale.ROOT) + "=" + quote(color.value());
        }
    }

    /** How an arrow that is not solid is drawn, each style named as its constant in lower case. */
    private enum ArrowStyle {
        DASHED,
        DOTTED;

        /** {@code style=<style>}. */
        @Override
        public String toString() {
            return "style=" + name().toLowerCase(Locale.ROOT);
        }
    }

    private GraphvizExporter() { }

    /**
     * Every declared edge, parallels included, in the view's order, and every sub-machine as a cluster, drawn with
     * {@link GraphvizTheme#defaults()}.
     */
    public static String render(@NonNull GraphView view) {
        return render(view, GraphvizTheme.defaults());
    }

    /** Every declared edge, parallels included, in the view's order, and every sub-machine as a cluster. */
    public static String render(@NonNull GraphView view, @NonNull GraphvizTheme theme) {
        StringBuilder out = new StringBuilder("digraph ").append(quote(view.name().value())).append(" {\n");
        out.append("    graph [rankdir=LR, ").append(Paint.BGCOLOR.render(theme.canvas()))
                .append(", pad=\"0.3\", nodesep=\"0.45\", ranksep=\"0.7\", ").append(font(12))
                .append(", ").append(Paint.FONTCOLOR.render(theme.ink()))
                .append(", labelloc=t, labeljust=l, label=<").append(bold(view.name().value())).append(">];\n");
        out.append("    node [shape=box, ").append(region(theme.ink(), theme.stateFill())).append(", ")
                .append(Paint.FONTCOLOR.render(theme.ink())).append(", ").append(font(12))
                .append(", penwidth=1.2, margin=\"0.18,0.06\"];\n");
        out.append("    edge [").append(Paint.COLOR.render(theme.muted())).append(", ")
                .append(Paint.FONTCOLOR.render(theme.ink())).append(", ").append(font(10))
                .append(", penwidth=1.1, arrowsize=0.7];\n");
        if (!view.submachines().isEmpty()) {
            out.append("    compound=true;\n");
        }
        Level.of(view, "", theme).render(out, "    ");
        return out.append("}\n").toString();
    }

    /**
     * The attributes of the font of a text {@code size} points high. The name is a PostScript one that Graphviz knows,
     * so that it sizes boxes with Helvetica's widths even where it has no font library, and writes SVG text as
     * {@code Helvetica,sans-Serif}.
     */
    private static String font(int size) {
        return "fontname=Helvetica, fontsize=" + size;
    }

    /** The attributes of a filled shape with round corners: a state, or the region of a sub-machine. */
    private static String region(Color border, Color fill) {
        return "style=\"rounded,filled\", " + Paint.COLOR.render(border) + ", " + Paint.FILLCOLOR.render(fill);
    }

    /**
     * The identifier of a node, a note or a cluster in the document. The exporter allocates each one, so a name of the
     * graph, which may be any text, is a label and never one of these.
     */
    private record DotId(String value) {

        @Override
        public String toString() {
            return value;
        }
    }

    /**
     * One graph of the drawing, the view's own or a sub-machine's, whose IDs carry {@code prefix}, drawn with
     * {@code theme}: its states by internal ID in allocation order, the index of each bound state among the view's
     * sub-machines, and each state's policy.
     */
    private record Level(GraphView view, String prefix, GraphvizTheme theme, Map<StateName, DotId> nodes,
                         Map<StateName, Integer> bound, Map<StateName, PolicyView> policies) {

        static Level of(GraphView view, String prefix, GraphvizTheme theme) {
            Map<StateName, DotId> nodes = new LinkedHashMap<>();
            view.states().forEach((StateName state) -> addState(nodes, state));
            for (TransitionView transition : view.transitions()) {
                addState(nodes, transition.from());
                addState(nodes, transition.to());
            }
            addState(nodes, view.initial());
            view.terminals().stream().sorted().forEach((StateName state) -> addState(nodes, state));
            for (WatchView watch : view.watches()) {
                addState(nodes, watch.state());
            }
            Map<StateName, Integer> bound = new LinkedHashMap<>();
            for (int j = 0; j < view.submachines().size(); j++) {
                bound.putIfAbsent(view.submachines().get(j).state(), j);
            }
            Map<StateName, PolicyView> policies = new LinkedHashMap<>();
            for (PolicyView policy : view.policies()) {
                policies.putIfAbsent(policy.state(), policy);
            }
            return new Level(view, prefix, theme, nodes, bound, policies);
        }

        private static void addState(Map<StateName, DotId> nodes, StateName state) {
            nodes.computeIfAbsent(state, (StateName ignored) -> new DotId("n" + nodes.size()));
        }

        void render(StringBuilder out, String indent) {
            out.append(indent).append(initial()).append(" [shape=point, width=0.14, height=0.14, ")
                    .append(Paint.FILLCOLOR.render(theme.ink())).append(", label=\"\"];\n");
            nodes.forEach((StateName state, DotId id) -> {
                if (bound.containsKey(state)) {
                    return;
                }
                out.append(indent).append(prefix).append(id).append(" [label=").append(quote(state.value()));
                if (view.terminals().contains(state)) {
                    out.append(", peripheries=2, ").append(Paint.FILLCOLOR.render(theme.ink())).append(", ")
                            .append(Paint.FONTCOLOR.render(theme.stateFill()));
                }
                Optional<PolicyView> policy = policy(state);
                if (policy.isPresent()) {
                    out.append(", ").append(tooltip(policy.get()));
                }
                out.append("];\n");
            });
            renderClusters(out, indent);
            renderEdges(out, indent);
            renderWatches(out, indent);
        }

        /**
         * Each sub-machine as a cluster: its title, its region's colors, its policy's tooltip, its anchor and the
         * child's own graph.
         */
        private void renderClusters(StringBuilder out, String indent) {
            for (int j = 0; j < view.submachines().size(); j++) {
                String inner = indent + "    ";
                SubmachineView submachine = view.submachines().get(j);
                out.append(indent).append("subgraph ").append(cluster(j)).append(" {\n");
                out.append(inner).append("label=<").append(bold(submachine.state().value()))
                        .append(colored(theme.muted(), ": " + html(submachine.child().name().value())))
                        .append(">;\n");
                out.append(inner).append("graph [").append(region(theme.clusterBorder(), theme.clusterFill()))
                        .append(", fontsize=11, penwidth=1.2];\n");
                Optional<PolicyView> policy = policy(submachine.state());
                if (policy.isPresent()) {
                    out.append(inner).append(tooltip(policy.get())).append(";\n");
                }
                out.append(inner).append(anchor(j)).append(" [shape=point, style=invis, label=\"\"];\n");
                child(j).render(out, inner);
                out.append(indent).append("}\n");
            }
        }

        /**
         * The initial arrow, then every declared edge in the view's order: an exit from each terminal state that
         * selects it, any other edge from its state, and either from the anchor of the cluster it leaves when that
         * state holds a sub-machine.
         */
        private void renderEdges(StringBuilder out, String indent) {
            arrow(out, indent, initial(), entry(view.initial()), Optional.empty(),
                    Optional.ofNullable(bound.get(view.initial())), List.of());
            for (TransitionView transition : view.transitions()) {
                List<String> attributes = attributes(transition);
                Optional<Integer> from = Optional.ofNullable(bound.get(transition.from()));
                Optional<Integer> to = Optional.ofNullable(bound.get(transition.to()));
                DotId head = entry(transition.to());
                List<StateName> terminals = from.isPresent()
                        ? terminalsSelecting(view.submachines().get(from.get()), transition.transition())
                        : List.of();
                if (!terminals.isEmpty()) {
                    Level child = child(from.get());
                    for (StateName terminal : terminals) {
                        Optional<Integer> held = Optional.ofNullable(child.bound().get(terminal));
                        arrow(out, indent, held.map(child::anchor).orElseGet(() -> child.node(terminal)), head, from,
                                to, held.map((Integer j) -> child.withTail(attributes, j, Optional.empty()))
                                        .orElse(attributes));
                    }
                } else if (from.isPresent()) {
                    arrow(out, indent, anchor(from.get()), head, from, to, withTail(attributes, from.get(), to));
                } else {
                    arrow(out, indent, node(transition.from()), head, Optional.empty(), to, attributes);
                }
            }
        }

        /** Each watch as a note, with a dashed connection from its state, or from the anchor of a bound state. */
        private void renderWatches(StringBuilder out, String indent) {
            for (int i = 0; i < view.watches().size(); i++) {
                WatchView watch = view.watches().get(i);
                DotId note = new DotId(prefix + "watch" + i);
                out.append(indent).append(note).append(" [shape=note, style=filled, ")
                        .append(Paint.COLOR.render(theme.watch())).append(", ")
                        .append(Paint.FILLCOLOR.render(theme.watchFill())).append(", ")
                        .append(Paint.FONTCOLOR.render(theme.watch())).append(", label=")
                        .append(quote("watches " + watch.peerEntity().getSimpleName())).append("];\n");
                Optional<Integer> at = Optional.ofNullable(bound.get(watch.state()));
                List<String> dashed = List.of(ArrowStyle.DASHED.toString(), "arrowhead=none",
                        Paint.COLOR.render(theme.watch()));
                if (at.isPresent()) {
                    arrow(out, indent, anchor(at.get()), note, Optional.empty(), Optional.empty(),
                            withTail(dashed, at.get(), Optional.empty()));
                } else {
                    arrow(out, indent, node(watch.state()), note, Optional.empty(), Optional.empty(), dashed);
                }
            }
        }

        /**
         * An edge's label, then the style of its arrow when it is a gate or external, and the color of its arrow and
         * identifier when it is automatic.
         */
        private List<String> attributes(TransitionView transition) {
            List<String> attributes = new ArrayList<>();
            attributes.add("label=" + label(transition, theme));
            if (transition.gate()) {
                attributes.add(ArrowStyle.DOTTED.toString());
            } else if (transition.external()) {
                attributes.add(ArrowStyle.DASHED.toString());
            }
            if (transition.automatic()) {
                attributes.add(Paint.COLOR.render(theme.automatic()));
                attributes.add(Paint.FONTCOLOR.render(theme.automatic()));
            }
            return attributes;
        }

        private Optional<PolicyView> policy(StateName state) {
            return Optional.ofNullable(policies.get(state));
        }

        /** The dot the arrow into the initial state comes from. */
        private DotId initial() {
            return new DotId(prefix + "initial");
        }

        DotId node(StateName state) {
            return new DotId(prefix + nodes.get(state));
        }

        private DotId cluster(int j) {
            return new DotId("cluster_" + submachineId(j));
        }

        private DotId anchor(int j) {
            return new DotId(submachineId(j) + "_anchor");
        }

        private Level child(int j) {
            return Level.of(view.submachines().get(j).child(), submachineId(j) + "_", theme);
        }

        /** What the IDs of the sub-machine {@code j} have in common. */
        private String submachineId(int j) {
            return prefix + "s" + j;
        }

        /** The node an arrow into {@code state} points at: its own, or the entry of the sub-machine bound to it. */
        DotId entry(StateName state) {
            Optional<Integer> j = Optional.ofNullable(bound.get(state));
            if (j.isEmpty()) {
                return node(state);
            }
            Level child = child(j.get());
            return child.entry(child.view().initial());
        }

        /** {@code attributeTexts}, then {@code ltail} for an arrow that leaves the cluster {@code from}. */
        private List<String> withTail(List<String> attributeTexts, int from, Optional<Integer> to) {
            if (to.isPresent() && to.get() == from) {
                return attributeTexts;
            }
            List<String> all = new ArrayList<>(attributeTexts);
            all.add("ltail=" + cluster(from));
            return all;
        }

        /**
         * One arrow; {@code lhead} when its head lies in the cluster {@code to} and its tail, in the cluster
         * {@code from} or outside every cluster, does not.
         */
        private void arrow(StringBuilder out, String indent, DotId tail, DotId head, Optional<Integer> from,
                           Optional<Integer> to, List<String> attributeTexts) {
            List<String> all = new ArrayList<>(attributeTexts);
            if (to.isPresent() && !to.equals(from)) {
                all.add("lhead=" + cluster(to.get()));
            }
            out.append(indent).append(tail).append(" -> ").append(head);
            if (!all.isEmpty()) {
                out.append(" [").append(String.join(", ", all)).append("]");
            }
            out.append(";\n");
        }
    }

    /** The terminal states of the child that {@code submachine} maps to {@code transition}, in declaration order. */
    private static List<StateName> terminalsSelecting(SubmachineView submachine, TransitionName transition) {
        List<StateName> terminals = new ArrayList<>();
        submachine.exits().forEach((StateName terminal, TransitionName exit) -> {
            if (exit.equals(transition)) {
                terminals.add(terminal);
            }
        });
        return terminals;
    }

    private static String quote(String text) {
        // Escape backslashes first so user text cannot invoke Graphviz substitutions such as \N.
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\\n") + "\"";
    }

    private static String tooltip(PolicyView policy) {
        List<String> parts = new ArrayList<>();
        parts.add("otherwise: " + policy.otherwise());
        policy.rejectionReasons().forEach((TransitionName transition, String reason) ->
                parts.add(transition + ": " + reason));
        return "tooltip=" + quote(String.join("; ", parts));
    }

    /**
     * An HTML-like label: the identifier in bold on the first line, then the kind mark, the automatic mark, the
     * action, guards and routing, every rule before the fallback, one per line in the {@code muted} color.
     */
    private static String label(TransitionView transition, GraphvizTheme theme) {
        List<String> parts = new ArrayList<>();
        if (transition.gate()) {
            parts.add("[gate]");
        }
        if (transition.external()) {
            parts.add("[external]");
        }
        if (transition.automatic()) {
            parts.add(transition.automaticPosition().map((Integer n) -> "[auto " + n + "]").orElse("[auto]"));
        }
        transition.action().ifPresent((ActionName action) -> parts.add(action.value()));
        if (transition.async()) {
            parts.add("[async]");
        }
        if (!transition.guards().isEmpty()) {
            parts.add(transition.guards().stream().map(GuardName::value)
                    .collect(Collectors.joining(", ", "[if ", "]")));
        }
        for (RecoveryView recovery : transition.recoveries()) {
            parts.add("[recover " + withoutPackage(recovery.kind()) + " -> " + recovery.transition()
                    + continuation(recovery.continues()) + "]");
        }
        transition.failureTransition().ifPresent((TransitionName id) -> parts.add("[onFailure " + id
                + continuation(transition.failureContinues()) + "]"));
        transition.watchText().ifPresent((String rule) -> parts.add("[watches " + rule + "]"));
        StringBuilder label = new StringBuilder("<").append(bold(transition.transition().value()));
        if (!parts.isEmpty()) {
            StringBuilder lines = new StringBuilder();
            for (String text : parts) {
                lines.append(html(text));
                endLine(lines);
            }
            endLine(label);
            label.append(colored(theme.muted(), lines.toString()));
        }
        return label.append(">").toString();
    }

    /** {@code markupText}, which is HTML already, in {@code color} inside an HTML-like label. */
    private static String colored(Color color, String markupText) {
        return "<font " + Paint.COLOR.render(color) + ">" + markupText + "</font>";
    }

    /** Ends a left-aligned line of an HTML-like label. */
    private static void endLine(StringBuilder out) {
        out.append("<br align=\"left\"/>");
    }

    /** {@code text} in bold inside an HTML-like label, or nothing when it is empty: Graphviz refuses an empty bold. */
    private static String bold(String text) {
        return text.isEmpty() ? "" : "<b>" + html(text) + "</b>";
    }

    /**
     * {@code text} inside an HTML-like label: the four XML specials as entities, each line break as the end of a
     * left-aligned line, a tab as a space, since Graphviz drops tabs there, and U+FFFD for a character XML forbids,
     * any of which would make Graphviz drop the label. A text with none of those characters comes back as it is.
     */
    private static String html(String text) {
        if (plain(text)) {
            return text;
        }
        StringBuilder out = new StringBuilder();
        for (char c : text.replace("\r\n", "\n").replace("\r", "\n").toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\n' -> endLine(out);
                case '\t' -> out.append(' ');
                default -> out.append(c < ' ' || c == '\uFFFE' || c == '\uFFFF' ? '\uFFFD' : c);
            }
        }
        return out.toString();
    }

    /** Whether {@link #html} would leave {@code text} unchanged: no XML special, no control and no forbidden char. */
    private static boolean plain(String text) {
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if (c < ' ' || c == '&' || c == '<' || c == '>' || c == '"' || c == '\uFFFE' || c == '\uFFFF') {
                return false;
            }
        }
        return true;
    }

    /** The word that ends the fragment of a route that continues the chain of automatic attempts. */
    private static String continuation(boolean continues) {
        return continues ? " continues" : "";
    }

    /** The binary name of {@code type} without its package, nested names still joined by {@code $}. */
    private static String withoutPackage(Class<?> type) {
        String binaryName = type.getName();
        return binaryName.substring(binaryName.lastIndexOf('.') + 1);
    }
}
