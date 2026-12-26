package io.github.graphmaquina.codegen.source;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Reads the local and anonymous classes of one member, each scan given the class bodies that enclose the trees it
 * reads, innermost first: every annotation written on such a class or on one of its methods and fields, with the
 * class bodies that enclose it, and the name of every local class, whatever block declares it.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class LocalClasses extends TreeScanner<Void, List<TypeHeader.LocalScope>> {

    private final SourceUnit unit;
    private final SourcePositions positions;
    private final List<TypeHeader.Marker> markers = new ArrayList<>();
    /** The class bodies that enclose each of {@link #markers}, at the same position. */
    private final List<List<TypeHeader.LocalScope>> scopes = new ArrayList<>();
    private final Set<SimpleName> names = new LinkedHashSet<>();

    /** The annotations read so far, in the order read, each with the class bodies around it and every local class. */
    List<TypeHeader.LocalMarker> markers() {
        List<TypeHeader.LocalMarker> found = new ArrayList<>();
        for (int at = 0; at < markers.size(); at++) {
            found.add(new TypeHeader.LocalMarker(markers.get(at), scopes.get(at), names));
        }
        return found;
    }

    @Override
    public Void visitClass(ClassTree local, List<TypeHeader.LocalScope> enclosing) {
        names.add(SourceHeaders.simpleName(local));
        body(local, Optional.of(supertypes(local)), enclosing);
        return null;
    }

    @Override
    public Void visitNewClass(NewClassTree creation, List<TypeHeader.LocalScope> enclosing) {
        if (creation.getClassBody() == null) {
            return super.visitNewClass(creation, enclosing);
        }
        scan(creation.getEnclosingExpression(), enclosing);
        scan(creation.getArguments(), enclosing);
        body(creation.getClassBody(), creation.getEnclosingExpression() == null
                ? Optional.of(List.of(erasure(creation.getIdentifier())))
                : Optional.empty(), enclosing);
        return null;
    }

    /** The arguments and the class body of an enum constant, which spells no supertype of its own. */
    void constant(NewClassTree creation, List<TypeHeader.LocalScope> enclosing) {
        scan(creation.getArguments(), enclosing);
        if (creation.getClassBody() != null) {
            body(creation.getClassBody(), Optional.of(List.of()), enclosing);
        }
    }

    /**
     * One class and everything it declares: the annotations on the class, read in {@code enclosing}, then the
     * ones on its methods and fields and the classes its members declare, read in its own body too.
     */
    private void body(ClassTree type, Optional<List<SpelledName>> supertypes, List<TypeHeader.LocalScope> enclosing) {
        add(type.getModifiers(), enclosing);
        List<SimpleName> memberTypes = new ArrayList<>();
        for (Tree declared : type.getMembers()) {
            if (declared instanceof ClassTree nested) {
                memberTypes.add(SourceHeaders.simpleName(nested));
            }
        }
        List<TypeHeader.LocalScope> inside = new ArrayList<>();
        inside.add(new TypeHeader.LocalScope(memberTypes, supertypes));
        inside.addAll(enclosing);
        for (Tree declared : type.getMembers()) {
            if (declared instanceof MethodTree method) {
                add(method.getModifiers(), inside);
            } else if (declared instanceof VariableTree field) {
                add(field.getModifiers(), inside);
            }
        }
        for (Tree declared : type.getMembers()) {
            if (declared instanceof ClassTree nested) {
                body(nested, Optional.of(supertypes(nested)), inside);
            } else if (declared instanceof VariableTree field && SourceHeaders.isEnumConstant(type, field)) {
                constant((NewClassTree) field.getInitializer(), inside);
            } else {
                scan(declared, inside);
            }
        }
    }

    private void add(ModifiersTree modifiers, List<TypeHeader.LocalScope> enclosing) {
        for (TypeHeader.Marker marker : SourceMarkers.read(unit, positions, modifiers)) {
            markers.add(marker);
            scopes.add(List.copyOf(enclosing));
        }
    }

    /** The supertypes {@code type} spells in its extends and implements clauses, without type arguments. */
    private static List<SpelledName> supertypes(ClassTree type) {
        List<SpelledName> supertypes = new ArrayList<>();
        if (type.getExtendsClause() != null) {
            supertypes.add(erasure(type.getExtendsClause()));
        }
        for (Tree implemented : type.getImplementsClause()) {
            supertypes.add(erasure(implemented));
        }
        return supertypes;
    }

    /** {@code tree} as spelled without type arguments, so {@code Outer<String>.Inner} as {@code Outer.Inner}. */
    private static SpelledName erasure(Tree tree) {
        return TreeTypeUses.type(tree, Map.of()) instanceof TypeUse.Declared declared
                ? declared.name()
                : TreeTypeUses.spelled(tree);
    }
}
