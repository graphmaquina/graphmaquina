package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.ReasonConstant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javax.lang.model.element.Element;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import lombok.AccessLevel;
import lombok.Getter;

/**
 * How one generated file writes the types it needs.
 *
 * <p>A simple name means, inside the generated class, whatever the scope of that class resolves it to, so a type
 * is written by its simple name only where that resolution yields the type itself:</p>
 * <ul>
 *   <li>a member type the class declares or inherits owns its simple name throughout the class, so every other
 *       type of that simple name is written fully qualified;</li>
 *   <li>otherwise the first type claiming a simple name keeps it, and is written by it where it resolves to that
 *       type: a top-level type of the file's own package is visible already, a {@code java.lang} type is visible
 *       unless a type of the file's own package takes its name, and any other type is imported, except one of the
 *       unnamed package, which no import can name, and, in a file of the unnamed package, one whose simple name a
 *       type of that package takes, since the import would hide that type, whose simple name is its only name;
 *       those exceptions are written qualified;</li>
 *   <li>every later type sharing that simple name is written fully qualified, so no two single-type imports
 *       collide.</li>
 * </ul>
 *
 * <p>A qualified name starts with a package, except that of a type of the unnamed package, which starts with the
 * top-level type it is or is nested in. {@link #written()} answers what the file then writes at the head of a
 * type reference, these two kinds of first segments apart, and which of them {@link #qualifier} wrote where an
 * expression reads them. No variable of the file may take one of them, because a variable of that name obscures
 * the package or the type it names wherever an expression could read it as the variable; the processor checks
 * all of them against the types of the file's scope, and the ones an expression reads against its fields.</p>
 */
final class Names {

    /** The single-type imports of the file, in claim order. */
    @Getter(AccessLevel.PACKAGE)
    private final Set<TypeName> imports = new LinkedHashSet<>();
    private final Map<TypeName, SpelledName> rendered = new LinkedHashMap<>();
    private final Map<SimpleName, TypeName> roots = new LinkedHashMap<>();
    private final Map<SimpleName, TypeName> typeRoots = new LinkedHashMap<>();
    private final Map<SimpleName, TypeName> simpleNames = new LinkedHashMap<>();
    private final Map<SimpleName, TypeName> expressions = new LinkedHashMap<>();

    /**
     * {@code types} maps each qualified name to the package that declares it, in the order the file claims them;
     * {@code scope} is what the generated class already sees besides its imports.
     */
    Names(PackageName packageName, Map<TypeName, PackageName> types, Scope scope) {
        Set<SimpleName> claimed = new LinkedHashSet<>();
        for (Map.Entry<TypeName, PackageName> type : types.entrySet()) {
            TypeName qualified = type.getKey();
            PackageName owner = type.getValue();
            SimpleName simple = qualified.simpleName();
            boolean topLevel = qualified.equals(owner.type(simple));
            if (scope.members().containsKey(simple)) {
                render(qualified, owner, scope.members().get(simple).filter(qualified::equals).isPresent());
            } else if (!claimed.add(simple)) {
                render(qualified, owner, false);
            } else if (topLevel && owner.equals(packageName)) {
                render(qualified, owner, true);
            } else if (topLevel && owner.equals(PackageName.JAVA_LANG)) {
                render(qualified, owner, !scope.packageTypes().test(simple));
            } else if (owner.isUnnamed() || (packageName.isUnnamed() && scope.packageTypes().test(simple))) {
                render(qualified, owner, false);
            } else {
                imports.add(qualified);
                render(qualified, owner, true);
            }
        }
    }

    /**
     * The scope a generated class sees besides its imports: the member types it declares or inherits, by simple
     * name, and whether a top-level type of its package takes a simple name.
     *
     * <p>A simple name that two different member types of the interface the class implements or of its
     * superinterfaces take, wherever they are in that hierarchy, maps to none, so every type of that name is written
     * qualified. That covers two member types the class inherits from two
     * interfaces, where the name resolves to neither, and one that hides another of its name from a superinterface,
     * where the name resolves to the hiding one: a qualified name is correct in both. A member type the class
     * declares itself takes its name whatever the interfaces hold.</p>
     */
    record Scope(Map<SimpleName, Optional<TypeName>> members, Predicate<SimpleName> packageTypes) {

        Scope {
            members = Map.copyOf(members);
        }

        /**
         * The scope of a class of {@code packageName} that implements {@code implemented} and declares the
         * member types {@code declared}, simple name to qualified name, which hide the ones it inherits.
         *
         * <p>Whether a top-level type of the package takes a simple name is asked of {@code elements} by that
         * type's qualified name, for that name alone and only when the file needs to know: for a {@code java.lang}
         * type it writes and, in a file of the unnamed package, for every type it would import. That lookup finds
         * the type wherever javac finds it when it resolves the simple name as a type of that package: among the
         * sources it compiles, on the source path or on the class path. A type declared in a source file named
         * after another type, an auxiliary class, is found only once javac has read that file, which may come
         * after this lookup. A member type the qualified name resolves to, as it does when a class of the unnamed
         * package is named like the first segment of the package and nests a type of that canonical name, is no
         * type of the package and does not count.</p>
         *
         * <p>Unlike a listing of the package's members, the lookup does not make javac read every file of the
         * package that the source path holds, among them files the build leaves out of the compilation. It does
         * read a file named after a type it asks for, which in the unnamed package can be one that javac would not
         * read to compile the file: a file named like a type the file imports.</p>
         */
        static Scope of(Elements elements, PackageName packageName, TypeElement implemented,
                        Map<SimpleName, TypeName> declared) {
            Map<SimpleName, Optional<TypeName>> members = new LinkedHashMap<>();
            inherit(implemented, members, new LinkedHashSet<>());
            declared.forEach((SimpleName simple, TypeName member) -> members.put(simple, Optional.of(member)));
            return new Scope(members, (SimpleName simple) -> {
                TypeElement type = elements.getTypeElement(packageName.type(simple).value());
                return type != null && type.getEnclosingElement() instanceof PackageElement owner
                        && owner.getQualifiedName().contentEquals(packageName.value());
            });
        }

        /**
         * Every member type of {@code type} and of its superinterfaces, by simple name; a name two different ones
         * take maps to none. An interface's member types are all public, so a class implementing it
         * inherits every one it does not hide.
         */
        private static void inherit(TypeElement type, Map<SimpleName, Optional<TypeName>> members,
                                    Set<TypeName> visited) {
            if (!visited.add(ElementNames.type(type))) {
                return;
            }
            for (Element member : type.getEnclosedElements()) {
                if (member instanceof TypeElement nested) {
                    members.merge(ElementNames.simple(nested), Optional.of(ElementNames.type(nested)),
                            (Optional<TypeName> previous, Optional<TypeName> found) ->
                                    previous.equals(found) ? previous : Optional.empty());
                }
            }
            for (TypeMirror supertype : type.getInterfaces()) {
                if (supertype instanceof DeclaredType declared && declared.asElement() instanceof TypeElement element) {
                    inherit(element, members, visited);
                }
            }
        }
    }

    /** {@code types} with {@code type} claimed after the types already in it, with the package that declares it. */
    static void claim(Map<TypeName, PackageName> types, TypeElement type) {
        types.putIfAbsent(ElementNames.type(type), ElementNames.packageOf(type));
    }

    /** The same for a top-level type known by its name only. */
    static void claim(Map<TypeName, PackageName> types, TypeName topLevel) {
        types.putIfAbsent(topLevel, topLevel.topLevelPackage());
    }

    /**
     * How the file writes the type: its simple name when that name resolves to it, its qualified name otherwise.
     *
     * @throws IllegalArgumentException if the file never claimed {@code type}
     */
    SpelledName of(TypeName type) {
        SpelledName name = rendered.get(type);
        if (name == null) {
            throw new IllegalArgumentException(type + " is not a type this file claimed");
        }
        return name;
    }

    /**
     * How the file writes the type where an expression reads a member of it, a method it calls or a constant it
     * reads: as {@link #of} writes it, noting the identifier that heads that name as one an expression reads, where
     * a field of that name would be read instead.
     *
     * @throws IllegalArgumentException if the file never claimed {@code type}
     */
    SpelledName qualifier(TypeName type) {
        SpelledName name = of(type);
        expressions.putIfAbsent(name.firstSegment(), type);
        return name;
    }

    SpelledName of(TypeElement type) {
        return of(ElementNames.type(type));
    }

    SpelledName qualifier(TypeElement type) {
        return qualifier(ElementNames.type(type));
    }

    /** An expression that reads {@code state}, a state of the machine {@code types}, from its enum. */
    String constantExpression(MachineTypes types, StateName state) {
        return qualifier(types.statesElement()) + "." + state;
    }

    /** An expression that reads {@code transition}, an identifier of the machine {@code types}, from its enum. */
    String constantExpression(MachineTypes types, TransitionName transition) {
        return qualifier(types.transitionsElement()) + "." + transition;
    }

    /** An expression that reads {@code reason} from its enum. */
    String constantExpression(ReasonConstant reason) {
        return qualifier(reason.type()) + "." + reason.name();
    }

    /**
     * What the file writes at the head of a type reference: the first segment of every qualified name, a package
     * or a top-level type of the unnamed package, and every simple name, with the ones that {@link #qualifier}
     * noted so far.
     */
    Written written() {
        return new Written(roots, typeRoots, simpleNames, expressions);
    }

    /**
     * Writes the type of {@code owner}, its package, by its simple name, or else by its qualified name, whose first
     * segment is a package or, for a type of the unnamed package, the top-level type it is or is nested in.
     */
    private void render(TypeName type, PackageName owner, boolean bySimpleName) {
        if (bySimpleName) {
            SimpleName simple = type.simpleName();
            rendered.put(type, new SpelledName(simple.value()));
            simpleNames.putIfAbsent(simple, type);
            return;
        }
        rendered.put(type, SpelledName.of(type));
        Map<SimpleName, TypeName> heads = owner.isUnnamed() ? typeRoots : roots;
        heads.putIfAbsent(type.firstSegment(), type);
    }
}
