package io.github.graphmaquina.codegen.source;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.WildcardTree;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Translates the type trees an original source spells into the {@link TypeUse}s of its headers, and spells them as
 * the declaration writes them. A tree is read unresolved: a simple name is a type variable exactly when
 * {@code variables} holds a type parameter of that name in scope, and every other name is kept as written. A member
 * type may still take that name over, which {@link DeclarationIndex#canonicalize} tells.
 *
 * <p>{@link MirrorTypeUses} reads the binaries of the classpath into the same model from the type mirrors javac
 * resolved them into, which already know their type variables and canonical names. The two produce one model from two
 * different ones, syntax and resolved types, so they share no reading.</p>
 */
final class TreeTypeUses {

    private TreeTypeUses() {
    }

    static TypeUse type(Tree tree, Map<TypeParameterName, TypeParameterKey> variables) {
        switch (tree.getKind()) {
            case IDENTIFIER -> {
                TypeParameterName name = new TypeParameterName(((IdentifierTree) tree).getName().toString());
                TypeParameterKey key = variables.get(name);
                return key == null ? TypeUse.Declared.of(spelled(tree)) : new TypeUse.Variable(name, key);
            }
            case MEMBER_SELECT -> {
                return qualified((MemberSelectTree) tree, variables);
            }
            case PARAMETERIZED_TYPE -> {
                ParameterizedTypeTree parameterized = (ParameterizedTypeTree) tree;
                List<TypeUse> arguments = new ArrayList<>();
                for (Tree argument : parameterized.getTypeArguments()) {
                    arguments.add(type(argument, variables));
                }
                TypeUse base = type(parameterized.getType(), variables);
                return base instanceof TypeUse.Declared declared
                        ? new TypeUse.Declared(declared.name(), arguments, declared.owner())
                        : base;
            }
            case ARRAY_TYPE -> {
                return new TypeUse.Array(type(((ArrayTypeTree) tree).getType(), variables));
            }
            case PRIMITIVE_TYPE -> {
                return new TypeUse.Primitive(((PrimitiveTypeTree) tree).getPrimitiveTypeKind());
            }
            case EXTENDS_WILDCARD -> {
                return new TypeUse.Wildcard(
                        Optional.of(type(((WildcardTree) tree).getBound(), variables)), Optional.empty());
            }
            case SUPER_WILDCARD -> {
                return new TypeUse.Wildcard(Optional.empty(),
                        Optional.of(type(((WildcardTree) tree).getBound(), variables)));
            }
            case UNBOUNDED_WILDCARD -> {
                return TypeUse.Wildcard.unbounded();
            }
            case ANNOTATED_TYPE -> {
                return type(((AnnotatedTypeTree) tree).getUnderlyingType(), variables);
            }
            default -> {
                return TypeUse.Declared.of(spelled(tree));
            }
        }
    }

    /**
     * The use a qualified name spells: a member type selected from a parameterized type, or from a member type selected
     * that way, keeps the type it was selected from as its owner; any other qualified name is a declared type, as
     * written.
     */
    private static TypeUse qualified(MemberSelectTree select, Map<TypeParameterName, TypeParameterKey> variables) {
        TypeUse selected = type(select.getExpression(), variables);
        if (selected instanceof TypeUse.Declared owner
                && (!owner.arguments().isEmpty() || owner.owner().isPresent())) {
            return new TypeUse.Declared(
                    owner.name().select(new SimpleName(select.getIdentifier().toString())), List.of(),
                    Optional.of(owner));
        }
        return TypeUse.Declared.of(spelled(select));
    }

    /** The name {@code tree}, the use of a type or an import, spells. */
    static SpelledName spelled(Tree tree) {
        return new SpelledName(renderSpelling(tree));
    }

    /**
     * {@code tree}, the use of a type, as the source spells it, which is how the owner of a method's type parameters
     * stays the same however often it is read.
     */
    static RenderedType rendered(Tree tree) {
        return new RenderedType(renderSpelling(tree));
    }

    private static String renderSpelling(Tree tree) {
        switch (tree.getKind()) {
            case IDENTIFIER -> {
                return ((IdentifierTree) tree).getName().toString();
            }
            case MEMBER_SELECT -> {
                MemberSelectTree select = (MemberSelectTree) tree;
                return renderSpelling(select.getExpression()) + '.' + select.getIdentifier();
            }
            case PARAMETERIZED_TYPE -> {
                ParameterizedTypeTree parameterized = (ParameterizedTypeTree) tree;
                List<String> arguments = new ArrayList<>();
                for (Tree argument : parameterized.getTypeArguments()) {
                    arguments.add(renderSpelling(argument));
                }
                return renderSpelling(parameterized.getType()) + '<' + String.join(", ", arguments) + '>';
            }
            case ARRAY_TYPE -> {
                return renderSpelling(((ArrayTypeTree) tree).getType()) + "[]";
            }
            case PRIMITIVE_TYPE -> {
                return new TypeUse.Primitive(((PrimitiveTypeTree) tree).getPrimitiveTypeKind()).render().value();
            }
            case EXTENDS_WILDCARD -> {
                return "? extends " + renderSpelling(((WildcardTree) tree).getBound());
            }
            case SUPER_WILDCARD -> {
                return "? super " + renderSpelling(((WildcardTree) tree).getBound());
            }
            case UNBOUNDED_WILDCARD -> {
                return "?";
            }
            case ANNOTATED_TYPE -> {
                return renderSpelling(((AnnotatedTypeTree) tree).getUnderlyingType());
            }
            default -> {
                return tree.toString();
            }
        }
    }
}
