package io.github.graphmaquina.annotation.internal;

import lombok.NonNull;

/**
 * The receiver the {@code structure()} of a machine's companion calls an instance member of a collaborator on. That
 * method builds the machine's definition with no collaborator bound, so each action, guard, hook or lookup it declares
 * that calls an instance member of one asks this class for the receiver, which never answers: it throws
 * {@link IllegalStateException}, which names the collaborator and the companion, when the callable runs, never while
 * the definition is built, inspected or drawn.
 *
 * <p>This class is internal processor SPI: only the code the annotation processor generates calls it. Applications
 * must not use it directly.
 */
public final class UnboundCollaborator {

    private UnboundCollaborator() { }

    /**
     * Never returns: refuses to stand for {@code collaboratorText} in the definition {@code companionText}'s
     * {@code structure()} built.
     *
     * @param collaboratorText the qualified name of the class whose instance member the callable calls
     * @param companionText the qualified name of the companion whose {@code structure()} built the definition
     * @param <T> the type of the collaborator, which only lets the generated call compile as it does in
     *            {@code graph(...)}
     * @return nothing: it always throws
     * @throws IllegalStateException always, naming the collaborator and the companion
     */
    public static <T> T of(@NonNull String collaboratorText, @NonNull String companionText) {
        throw new IllegalStateException(companionText + "." + CompanionMethod.STRUCTURE + "() binds no "
                + collaboratorText + ": build a machine from " + companionText + "." + CompanionMethod.GRAPH + "(...)");
    }
}
