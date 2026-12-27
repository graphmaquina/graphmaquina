package io.github.graphmaquina.codegen.vocabulary;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.annotation.GraphGuard;
import io.github.graphmaquina.annotation.GraphPeers;
import io.github.graphmaquina.annotation.Timeout;
import io.github.graphmaquina.annotation.internal.GeneratedSymbol;
import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.annotation.internal.VocabularyKind;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The names of the vocabulary: the ones the generated sources and the library declare, whatever the constants are. */
class VocabularyTest {

    @Test
    void theElementsOfTheGeneratedAnnotationsHaveTheNamesAnApplicationWrites() {
        assertEquals(List.of("initial", "terminals", "allowsCycle", "automaticChain", "state", "id", "afterCommit"),
                names(AnnotationElement.Definition.values()));
        assertEquals(List.of("state", "otherwise"), names(AnnotationElement.StatePolicy.values()));
        assertEquals(List.of("id", "from", "to", "action", "guards", "onFailure", "failsOn", "recoveries", "timeout",
                "automatic", "onFailureContinues", "gate", "external", "afterCommit"),
                names(AnnotationElement.Transition.values()));
        assertEquals(List.of("kind", "transition", "failsOn", "continueChain"),
                names(AnnotationElement.Recovery.values()));
        assertEquals(List.of("from", "transition", "reason"), names(AnnotationElement.Reject.values()));
        assertEquals(List.of("id"), names(AnnotationElement.Check.values()));
        assertEquals(List.of("value"), names(AnnotationElement.Choice.values()));
        assertEquals(List.of("from", "transitions"), names(AnnotationElement.AutomaticOrder.values()));
        assertEquals(List.of("value"), names(AnnotationElement.Container.values()));
        assertEquals(List.of("state", "peers", "owner", "ownerLookup", "rules"),
                names(AnnotationElement.Watch.values()));
        assertEquals(List.of("condition", "allIn", "anyIn", "noneIn", "transition"),
                names(AnnotationElement.When.values()));
        assertEquals(List.of("state", "child", "parent", "parentLookup", "exits"),
                names(AnnotationElement.Submachine.values()));
        assertEquals(List.of("on", "transition"), names(AnnotationElement.Exit.values()));
    }

    @Test
    void theElementsOfTheLibrarysAnnotationsAreTheOnesItDeclares() {
        Map<Class<? extends Annotation>, AnnotationElement[]> declared = new LinkedHashMap<>();
        declared.put(GeneratedVocabulary.class, AnnotationElement.GeneratedVocabulary.values());
        declared.put(GeneratedSymbol.class, AnnotationElement.GeneratedSymbol.values());
        declared.put(Timeout.class, AnnotationElement.Timeout.values());
        declared.put(GraphGuard.class, AnnotationElement.GraphGuard.values());
        declared.put(GraphPeers.class, AnnotationElement.GraphPeers.values());
        declared.forEach((Class<? extends Annotation> type, AnnotationElement[] elements) ->
                assertEquals(Arrays.stream(type.getDeclaredMethods()).map(Method::getName).collect(Collectors.toSet()),
                        Set.copyOf(names(elements)), type.getName()));
    }

    @Test
    void theAnnotationsHaveTheNamesAnApplicationWrites() {
        assertEquals(List.of("Definition", "StatePolicies", "StatePolicy", "Transitions", "Transition", "Recovery",
                "Rejects", "Reject", "Check", "Choice", "AutomaticOrders", "AutomaticOrder", "Watches", "Watch", "When",
                "Submachines", "Submachine", "Exit"),
                Stream.of(VocabularyAnnotation.values())
                        .map((VocabularyAnnotation annotation) -> annotation.simpleName().value()).toList());
    }

    @Test
    void everyKindHasOneAnnotationNamedLikeIt() {
        for (VocabularyKind kind : VocabularyKind.values()) {
            VocabularyAnnotation annotation = VocabularyAnnotation.of(kind);
            assertEquals(kind, annotation.kind());
            assertEquals(kind.name().replace("_", ""),
                    annotation.simpleName().value().toUpperCase(Locale.ROOT));
        }
        assertEquals(VocabularyKind.values().length, VocabularyAnnotation.values().length);
    }

    @Test
    void theRepeatableAnnotationsAreTheOnesWithAContainer() {
        Map<VocabularyKind, VocabularyKind> containers = new LinkedHashMap<>();
        for (VocabularyKind kind : EnumSet.allOf(VocabularyKind.class)) {
            VocabularyAnnotation.of(kind).container()
                    .ifPresent((VocabularyAnnotation container) -> containers.put(kind, container.kind()));
        }
        assertEquals(Map.of(VocabularyKind.STATE_POLICY, VocabularyKind.STATE_POLICIES,
                VocabularyKind.TRANSITION, VocabularyKind.TRANSITIONS, VocabularyKind.REJECT, VocabularyKind.REJECTS,
                VocabularyKind.WATCH, VocabularyKind.WATCHES, VocabularyKind.SUBMACHINE, VocabularyKind.SUBMACHINES,
                VocabularyKind.AUTOMATIC_ORDER, VocabularyKind.AUTOMATIC_ORDERS), containers);
    }

    private static List<String> names(AnnotationElement... elements) {
        return Stream.of(elements).map((AnnotationElement element) -> element.memberName().value()).toList();
    }
}
