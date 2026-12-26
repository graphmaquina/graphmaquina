package io.github.graphmaquina.codegen.vocabulary;

import io.github.graphmaquina.codegen.name.MemberName;
import java.util.Locale;

/**
 * An element of an annotation the processor reads. The generator writes the declarations of the vocabulary annotations,
 * and the uses of {@code GeneratedVocabulary} and {@code GeneratedSymbol}, with the same constants the processor reads
 * them with, so an element renamed on one side is renamed on the other.
 *
 * <p>There is one enum per annotation, named like it, because a name does not mean one thing: {@code state} is a property
 * in {@code Definition}, the states of the machine in {@code StatePolicy} and a state of the owner in {@code Watch}. The
 * name Java gives an element is the constant's in camel case.</p>
 */
public sealed interface AnnotationElement {

    /** The name the annotation declares the element under. */
    default MemberName memberName() {
        StringBuilder name = new StringBuilder();
        for (String word : ((Enum<?>) this).name().split("_")) {
            name.append(name.isEmpty() ? word.toLowerCase(Locale.ROOT)
                    : word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT));
        }
        return new MemberName(name.toString());
    }

    /** The elements of a machine's {@code Definition}. */
    enum Definition implements AnnotationElement {
        INITIAL, TERMINALS, ALLOWS_CYCLE, AUTOMATIC_CHAIN, STATE, ID, AFTER_COMMIT
    }

    /** The elements of a machine's {@code StatePolicy}. */
    enum StatePolicy implements AnnotationElement { STATE, OTHERWISE }

    /** The elements of a machine's {@code Transition}. */
    enum Transition implements AnnotationElement {
        ID, FROM, TO, ACTION, GUARDS, ON_FAILURE, FAILS_ON, RECOVERIES, TIMEOUT, AUTOMATIC, ON_FAILURE_CONTINUES, GATE,
        EXTERNAL, AFTER_COMMIT
    }

    /** The elements of a machine's {@code Recovery}. */
    enum Recovery implements AnnotationElement { KIND, TRANSITION, FAILS_ON, CONTINUE_CHAIN }

    /** The elements of a machine's {@code Reject}. */
    enum Reject implements AnnotationElement { FROM, TRANSITION, REASON }

    /** The one element of a machine's {@code Check}. */
    enum Check implements AnnotationElement { ID }

    /** The one element of a machine's {@code Choice}, its candidates. */
    enum Choice implements AnnotationElement { VALUE }

    /** The elements of a machine's {@code AutomaticOrder}. */
    enum AutomaticOrder implements AnnotationElement { FROM, TRANSITIONS }

    /** The one element of every container of a repeatable annotation, the declarations it holds. */
    enum Container implements AnnotationElement { VALUE }

    /** The elements of a pair's {@code Watch}. */
    enum Watch implements AnnotationElement { STATE, PEERS, OWNER, OWNER_LOOKUP, RULES }

    /** The elements of a pair's {@code When}. */
    enum When implements AnnotationElement { CONDITION, ALL_IN, ANY_IN, NONE_IN, TRANSITION }

    /** The elements of a pair's {@code Submachine}. */
    enum Submachine implements AnnotationElement { STATE, CHILD, PARENT, PARENT_LOOKUP, EXITS }

    /** The elements of a pair's {@code Exit}. */
    enum Exit implements AnnotationElement { ON, TRANSITION }

    /** The elements of the metadata every vocabulary annotation carries, which the library declares. */
    enum GeneratedVocabulary implements AnnotationElement { MACHINE, PEER, VALUE }

    /** The elements of the metadata every symbol type carries, which the library declares. */
    enum GeneratedSymbol implements AnnotationElement { HOST, MEMBER, KINDS }

    /** The elements of the library's {@code Timeout}. */
    enum Timeout implements AnnotationElement { SECONDS, NANOS }

    /** The one element of the library's {@code GraphGuard}. */
    enum GraphGuard implements AnnotationElement { PROPAGATES }

    /** The one element of the library's {@code GraphPeers}. */
    enum GraphPeers implements AnnotationElement { VALUE }
}
