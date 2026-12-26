package io.github.graphmaquina.codegen.source;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.util.SourcePositions;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SpelledName;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads the annotations written on a declaration of a parsed unit, for {@link SourceHeaders} and {@link LocalClasses}:
 * the name of each and its class literals, both as spelled.
 */
final class SourceMarkers {

    /** What javac reads after the dot of a class literal, {@code pay.Orders.class}, in the place of a member's name. */
    private static final MemberName CLASS_LITERAL = new MemberName("class");

    private SourceMarkers() {
    }

    /** The annotations {@code modifiers} carry, in the order written. */
    static List<TypeHeader.Marker> read(SourceUnit unit, SourcePositions positions,
            ModifiersTree modifiers) {
        List<TypeHeader.Marker> markers = new ArrayList<>();
        for (AnnotationTree annotation : modifiers.getAnnotations()) {
            List<SpelledName> classLiterals = new ArrayList<>();
            for (ExpressionTree argument : annotation.getArguments()) {
                classLiterals(argument, classLiterals);
            }
            markers.add(new TypeHeader.Marker(TreeTypeUses.spelled(annotation.getAnnotationType()), classLiterals,
                    Optional.of(SourceHeaders.location(unit, positions, annotation))));
        }
        return markers;
    }

    /** Collects the {@code X.class} arguments of an annotation without evaluating any other expression. */
    private static void classLiterals(ExpressionTree expression, List<SpelledName> classLiterals) {
        switch (expression.getKind()) {
            case ASSIGNMENT -> classLiterals(((AssignmentTree) expression).getExpression(), classLiterals);
            case NEW_ARRAY -> {
                List<? extends ExpressionTree> elements = ((NewArrayTree) expression).getInitializers();
                if (elements != null) {
                    for (ExpressionTree element : elements) {
                        classLiterals(element, classLiterals);
                    }
                }
            }
            case MEMBER_SELECT -> {
                MemberSelectTree select = (MemberSelectTree) expression;
                if (new MemberName(select.getIdentifier().toString()).equals(CLASS_LITERAL)) {
                    classLiterals.add(TreeTypeUses.spelled(select.getExpression()));
                }
            }
            default -> {
            }
        }
    }
}
