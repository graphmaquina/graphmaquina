package io.github.graphmaquina.codegen.vocabulary;

import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.name.SimpleName;
import java.lang.annotation.ElementType;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.NonNull;

/**
 * An annotation of the generated vocabulary: the kind its metadata declares, which the processor recognizes it by, the
 * name it has in every vocabulary, where it may be written and the container that holds it when it is repeated.
 */
@Getter
public enum VocabularyAnnotation {

    DEFINITION(VocabularyKind.DEFINITION, "Definition", ElementType.TYPE),
    STATE_POLICIES(VocabularyKind.STATE_POLICIES, "StatePolicies", ElementType.TYPE),
    STATE_POLICY(VocabularyKind.STATE_POLICY, "StatePolicy", STATE_POLICIES),
    TRANSITIONS(VocabularyKind.TRANSITIONS, "Transitions", ElementType.TYPE, ElementType.METHOD),
    TRANSITION(VocabularyKind.TRANSITION, "Transition", TRANSITIONS),
    RECOVERY(VocabularyKind.RECOVERY, "Recovery"),
    REJECTS(VocabularyKind.REJECTS, "Rejects", ElementType.TYPE),
    REJECT(VocabularyKind.REJECT, "Reject", REJECTS),
    CHECK(VocabularyKind.CHECK, "Check", ElementType.METHOD),
    CHOICE(VocabularyKind.CHOICE, "Choice", ElementType.METHOD),
    AUTOMATIC_ORDERS(VocabularyKind.AUTOMATIC_ORDERS, "AutomaticOrders", ElementType.TYPE),
    AUTOMATIC_ORDER(VocabularyKind.AUTOMATIC_ORDER, "AutomaticOrder", AUTOMATIC_ORDERS),
    WATCHES(VocabularyKind.WATCHES, "Watches", ElementType.TYPE),
    WATCH(VocabularyKind.WATCH, "Watch", WATCHES),
    WHEN(VocabularyKind.WHEN, "When"),
    SUBMACHINES(VocabularyKind.SUBMACHINES, "Submachines", ElementType.TYPE),
    SUBMACHINE(VocabularyKind.SUBMACHINE, "Submachine", SUBMACHINES),
    EXIT(VocabularyKind.EXIT, "Exit");

    private final VocabularyKind kind;
    private final SimpleName simpleName;
    /** Where it may be written; none for one that is written only inside another annotation. */
    private final List<ElementType> targets;
    /** The annotation that holds this one when it is repeated; empty for one that is not repeatable. */
    private final Optional<VocabularyAnnotation> container;

    VocabularyAnnotation(VocabularyKind kind, String spelling, ElementType... targets) {
        this.kind = kind;
        this.simpleName = new SimpleName(spelling);
        this.targets = List.of(targets);
        this.container = Optional.empty();
    }

    /** One held by {@code container} when it is repeated, which is written where its container is. */
    VocabularyAnnotation(VocabularyKind kind, String spelling, VocabularyAnnotation container) {
        this.kind = kind;
        this.simpleName = new SimpleName(spelling);
        this.targets = container.targets;
        this.container = Optional.of(container);
    }

    /** The annotation whose metadata declares {@code kind}. */
    public static VocabularyAnnotation of(@NonNull VocabularyKind kind) {
        return Stream.of(values()).filter((VocabularyAnnotation annotation) -> annotation.kind == kind).findFirst()
                .orElseThrow();
    }
}
