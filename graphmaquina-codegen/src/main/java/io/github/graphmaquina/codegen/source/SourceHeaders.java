package io.github.graphmaquina.codegen.source;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.SourcePositions;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.tools.Diagnostic;

/**
 * Reads the header of every type a parsed unit declares from its syntax tree, for {@link SourceDeclarations}, which
 * says what is read and which bodies are visited; the types are read through {@link TreeTypeUses}.
 */
final class SourceHeaders {

    private SourceHeaders() {
    }

    /**
     * Reads every type declaration of {@code unit}, nested declarations included: each one after the declarations
     * nested in it, and otherwise in source order. Each header carries the modifiers written on the declaration
     * plus the {@code public} and {@code static} the language implies for a nested one.
     */
    static List<TypeHeader> declarations(SourceUnit unit, SourcePositions positions) {
        TypeHeader.Scope scope = unit.scope();
        List<TypeHeader> headers = new ArrayList<>();
        for (Tree declaration : unit.tree().getTypeDecls()) {
            if (declaration instanceof ClassTree type) {
                read(unit, positions, scope, scope.packageName().type(simpleName(type)), Optional.empty(), type,
                        Map.of(), headers);
            }
        }
        return List.copyOf(headers);
    }

    private static void read(SourceUnit unit, SourcePositions positions, TypeHeader.Scope scope,
            TypeName canonicalName, Optional<ElementKind> enclosingKind, ClassTree type,
            Map<TypeParameterName, TypeParameterKey> inherited, List<TypeHeader> headers) {
        Map<TypeParameterName, TypeParameterKey> variables = new LinkedHashMap<>(inherited);
        List<TypeParameterName> typeParameters = new ArrayList<>();
        declareTypeParameters(new TypeParameterKey.OfType(canonicalName), type.getTypeParameters(), variables,
                typeParameters);

        List<TypeUse> supertypes = new ArrayList<>();
        if (type.getExtendsClause() != null) {
            supertypes.add(TreeTypeUses.type(type.getExtendsClause(), variables));
        }
        for (Tree implemented : type.getImplementsClause()) {
            supertypes.add(TreeTypeUses.type(implemented, variables));
        }

        List<TypeHeader.Member> members = new ArrayList<>();
        List<TypeHeader.LocalMarker> localMarkers = new ArrayList<>();
        List<MemberName> constants = new ArrayList<>();
        for (Tree member : type.getMembers()) {
            if (!(member instanceof ClassTree)) {
                localMarkers.addAll(localMarkers(unit, positions, type, member));
            }
            if (member instanceof ClassTree nested) {
                read(unit, positions, scope, canonicalName.member(simpleName(nested)), Optional.of(kind(type)),
                        nested, variables, headers);
            } else if (member instanceof MethodTree method) {
                if (method.getReturnType() != null) {
                    members.add(method(unit, positions, canonicalName, method, variables));
                }
            } else if (member instanceof VariableTree field) {
                if (isEnumConstant(type, field)) {
                    constants.add(new MemberName(field.getName().toString()));
                } else {
                    members.add(field(unit, positions, field, variables));
                }
            }
        }

        headers.add(new TypeHeader(canonicalName, kind(type), modifiers(type, enclosingKind), typeParameters,
                supertypes, members, SourceMarkers.read(unit, positions, type.getModifiers()), localMarkers, constants,
                scope, Optional.of(location(unit, positions, type))));
    }

    /**
     * Brings the type parameters of the declaration {@code owner} into scope, in declaration order: each one is
     * added to {@code variables} under its name, keyed by its position, the number of {@code names} before it, and
     * then its name is added to {@code names}.
     */
    private static void declareTypeParameters(TypeParameterKey.Owner owner,
            List<? extends TypeParameterTree> parameters, Map<TypeParameterName, TypeParameterKey> variables,
            List<TypeParameterName> names) {
        for (TypeParameterTree parameter : parameters) {
            TypeParameterName name = new TypeParameterName(parameter.getName().toString());
            variables.put(name, new TypeParameterKey(owner, names.size()));
            names.add(name);
        }
    }

    /**
     * The annotations written in the local and anonymous classes {@code member} of {@code owner} declares, at any
     * depth, in its body, its initializer or, for an enum constant, its class body: on such a class and on its methods
     * and fields. Each keeps the class bodies between {@code member} and it, and the local classes {@code member}
     * declares, which decide what its name means. Nothing else of the member is read.
     */
    private static List<TypeHeader.LocalMarker> localMarkers(SourceUnit unit, SourcePositions positions,
            ClassTree owner, Tree member) {
        LocalClasses classes = new LocalClasses(unit, positions);
        if (member instanceof VariableTree field && isEnumConstant(owner, field)) {
            classes.constant((NewClassTree) field.getInitializer(), List.of());
        } else {
            classes.scan(member, List.of());
        }
        return classes.markers();
    }

    /**
     * The modifiers written on {@code type} plus the ones the language implies for it, as javac records them for
     * a binary: a member type of an interface is public and static (JLS 9.5), and a nested enum, record or
     * interface is static (JLS 8.9, 8.10, 9.1.1.3). None of those is an inner class, so none of their uses
     * captures the parameterization of an enclosing type.
     */
    private static Set<Modifier> modifiers(ClassTree type, Optional<ElementKind> enclosingKind) {
        Set<Modifier> modifiers = EnumSet.noneOf(Modifier.class);
        modifiers.addAll(type.getModifiers().getFlags());
        if (enclosingKind.isPresent()) {
            if (enclosingKind.get() == ElementKind.INTERFACE || enclosingKind.get() == ElementKind.ANNOTATION_TYPE) {
                modifiers.add(Modifier.PUBLIC);
                modifiers.add(Modifier.STATIC);
            } else if (kind(type) != ElementKind.CLASS) {
                modifiers.add(Modifier.STATIC);
            }
        }
        return modifiers;
    }

    private static TypeHeader.Member method(SourceUnit unit, SourcePositions positions, TypeName declaringType,
            MethodTree method, Map<TypeParameterName, TypeParameterKey> enclosing) {
        List<RenderedType> spelledParameters = new ArrayList<>();
        for (VariableTree parameter : method.getParameters()) {
            spelledParameters.add(TreeTypeUses.rendered(parameter.getType()));
        }
        MemberName name = new MemberName(method.getName().toString());
        Map<TypeParameterName, TypeParameterKey> variables = new LinkedHashMap<>(enclosing);
        List<TypeParameterName> typeParameters = new ArrayList<>();
        declareTypeParameters(new TypeParameterKey.OfMethod(declaringType, name, spelledParameters),
                method.getTypeParameters(), variables, typeParameters);
        List<TypeUse> parameterTypes = new ArrayList<>();
        for (VariableTree parameter : method.getParameters()) {
            parameterTypes.add(TreeTypeUses.type(parameter.getType(), variables));
        }
        return new TypeHeader.Member(name, ElementKind.METHOD,
                method.getModifiers().getFlags(), typeParameters, parameterTypes,
                TreeTypeUses.type(method.getReturnType(), variables),
                SourceMarkers.read(unit, positions, method.getModifiers()),
                Optional.of(location(unit, positions, method)));
    }

    private static TypeHeader.Member field(SourceUnit unit, SourcePositions positions, VariableTree field,
            Map<TypeParameterName, TypeParameterKey> variables) {
        return new TypeHeader.Member(new MemberName(field.getName().toString()), ElementKind.FIELD,
                field.getModifiers().getFlags(), List.of(), List.of(), TreeTypeUses.type(field.getType(), variables),
                SourceMarkers.read(unit, positions, field.getModifiers()),
                Optional.of(location(unit, positions, field)));
    }

    /**
     * A member of an enum declaration is a constant when it is the synthesized field the parser produces for
     * one: its declared type is the enum's own simple name and its initializer is a class instantiation, which
     * no ordinary field of an enum can be.
     */
    static boolean isEnumConstant(ClassTree owner, VariableTree field) {
        return owner.getKind() == Tree.Kind.ENUM
                && field.getInitializer() != null
                && field.getInitializer().getKind() == Tree.Kind.NEW_CLASS
                && field.getType() instanceof IdentifierTree declared
                && declared.getName().contentEquals(owner.getSimpleName());
    }

    /** The simple name of {@code type}. */
    static SimpleName simpleName(ClassTree type) {
        return new SimpleName(type.getSimpleName().toString());
    }

    private static ElementKind kind(ClassTree type) {
        return switch (type.getKind()) {
            case INTERFACE -> ElementKind.INTERFACE;
            case ENUM -> ElementKind.ENUM;
            case RECORD -> ElementKind.RECORD;
            case ANNOTATION_TYPE -> ElementKind.ANNOTATION_TYPE;
            default -> ElementKind.CLASS;
        };
    }

    /** Where {@code tree} starts in {@code unit}, or the origin of the unit when javac does not tell. */
    static SourceLocation location(SourceUnit unit, SourcePositions positions, Tree tree) {
        long start = positions.getStartPosition(unit.tree(), tree);
        LineMap lineMap = unit.tree().getLineMap();
        if (start == Diagnostic.NOPOS || lineMap == null) {
            return unit.origin();
        }
        return new SourceLocation(unit.origin().path(), lineMap.getLineNumber(start),
                lineMap.getColumnNumber(start));
    }
}
