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
 * name it has in every vocabulary, which is the constant's in Pascal case, where it may be written and the container
 * that holds it when it is repeated.
 */
@Getter
public enum VocabularyAnnotation {

    DEFINITION(VocabularyKind.DEFINITION, ElementType.TYPE),
    STATE_POLICIES(VocabularyKind.STATE_POLICIES, ElementType.TYPE),
    STATE_POLICY(VocabularyKind.STATE_POLICY, STATE_POLICIES),
    TRANSITIONS(VocabularyKind.TRANSITIONS, ElementType.TYPE, ElementType.METHOD),
    TRANSITION(VocabularyKind.TRANSITION, TRANSITIONS),
    RECOVERY(VocabularyKind.RECOVERY),
    REJECTS(VocabularyKind.REJECTS, ElementType.TYPE),
    REJECT(VocabularyKind.REJECT, REJECTS),
    CHECK(VocabularyKind.CHECK, ElementType.METHOD),
    CHOICE(VocabularyKind.CHOICE, ElementType.METHOD),
    AUTOMATIC_ORDERS(VocabularyKind.AUTOMATIC_ORDERS, ElementType.TYPE),
    AUTOMATIC_ORDER(VocabularyKind.AUTOMATIC_ORDER, AUTOMATIC_ORDERS),
    WATCHES(VocabularyKind.WATCHES, ElementType.TYPE),
    WATCH(VocabularyKind.WATCH, WATCHES),
    WHEN(VocabularyKind.WHEN),
    SUBMACHINES(VocabularyKind.SUBMACHINES, ElementType.TYPE),
    SUBMACHINE(VocabularyKind.SUBMACHINE, SUBMACHINES),
    EXIT(VocabularyKind.EXIT);

    private final VocabularyKind kind;
    private final SimpleName simpleName;
    /** Where it may be written; none for one that is written only inside another annotation. */
    private final List<ElementType> targets;
    /** The annotation that holds this one when it is repeated; empty for one that is not repeatable. */
    private final Optional<VocabularyAnnotation> container;

    VocabularyAnnotation(VocabularyKind kind, ElementType... targets) {
        this.kind = kind;
        this.simpleName = SimpleName.of(this);
        this.targets = List.of(targets);
        this.container = Optional.empty();
    }

    /** One held by {@code container} when it is repeated, which is written where its container is. */
    VocabularyAnnotation(VocabularyKind kind, VocabularyAnnotation container) {
        this.kind = kind;
        this.simpleName = SimpleName.of(this);
        this.targets = container.targets;
        this.container = Optional.of(container);
    }

    /** The annotation whose metadata declares {@code kind}. */
    public static VocabularyAnnotation of(@NonNull VocabularyKind kind) {
        return Stream.of(values()).filter((VocabularyAnnotation annotation) -> annotation.kind == kind).findFirst()
                .orElseThrow();
    }
}
