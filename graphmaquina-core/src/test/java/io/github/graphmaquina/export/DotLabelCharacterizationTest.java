package io.github.graphmaquina.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.fixtures.RecoveryFixtures.PublicationFailures;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins, by the SHA-256 of the rendered DOT taken on v2.0.9 (e5521d52), how {@link GraphvizExporter} writes the label
 * of an edge whose identifier, action, guards, recovery identifiers, failure route and watch are made of plain text, of the XML
 * specials, of control characters (tabs, every line ending), of the two characters XML forbids, of backslashes and of
 * non-ASCII text, alone and mixed.
 */
class DotLabelCharacterizationTest {

    private static final List<String> PIECES = List.of("a", "Pay", " ", "&", "<", ">", "\"", "\t", "\n", "\r", "\r\n",
            "￾", "￿", "\u0001", "\u001F", "\\", "é", "-", "[x]", "");

    /** Failure kinds of a package and nested; the DOT writes each by its binary name without the package. */
    private static final List<Class<? extends FailureKind>> KINDS =
            List.of(PublicationFailures.Unavailable.class, PublicationFailures.Rejected.class);

    /** The states of the view, each of which leads to the next one. */
    private static final List<StateName> STATES =
            List.of(new StateName("S0"), new StateName("S1"), new StateName("S2"));

    @Test
    void labelsOfEveryKindOfTextKeepTheirDot() {
        Random random = new Random(0xD07_1ABEL);
        MessageDigest digest = sha256();
        for (int sample = 0; sample < 3_000; sample++) {
            digest.update(GraphvizExporter.render(view(random)).getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("b952b0a76fe57ee720fb2c6451afdeee6cde130b8d906e2a7fa911c511a49d44",
                HexFormat.of().formatHex(digest.digest()));
    }

    private static GraphView view(Random random) {
        List<TransitionView> transitions = new ArrayList<>();
        for (int from = 0; from < 2; from++) {
            transitions.add(edge(random, STATES.get(from), STATES.get(from + 1)));
        }
        return new GraphView(new MachineName("g"), STATES.getFirst(), Set.of(STATES.getLast()), STATES, transitions,
                List.of(), List.of());
    }

    private static TransitionView edge(Random random, StateName from, StateName to) {
        Optional<ActionName> action = optional(random).map(DotLabelCharacterizationTest::named).map(ActionName::new);
        List<RecoveryView> recoveries = random.nextBoolean() && action.isPresent()
                ? List.of(new RecoveryView(KINDS.get(random.nextInt(KINDS.size())), new TransitionName(text(random)),
                        List.of(), random.nextBoolean()))
                : List.of();
        return new TransitionView(from, new TransitionName(text(random)), to,
                action.isPresent() ? TransitionKind.ACTION : TransitionKind.MOVE, action,
                List.of(new GuardName(named(text(random))), new GuardName(named(text(random)))), random.nextBoolean(),
                optional(random).map(TransitionName::new), optional(random), recoveries,
                random.nextBoolean(), Optional.empty(), random.nextBoolean());
    }

    private static Optional<String> optional(Random random) {
        return random.nextBoolean() ? Optional.of(text(random)) : Optional.empty();
    }

    /** {@code text}, or a fixed one in place of a blank one, which no action and no guard can have as its name. */
    private static String named(String text) {
        return text.isBlank() ? "callback" : text;
    }

    private static String text(Random random) {
        StringBuilder text = new StringBuilder();
        for (int piece = random.nextInt(5); piece >= 0; piece--) {
            text.append(PIECES.get(random.nextInt(PIECES.size())));
        }
        return text.toString();
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException absent) {
            throw new IllegalStateException(absent);
        }
    }
}
