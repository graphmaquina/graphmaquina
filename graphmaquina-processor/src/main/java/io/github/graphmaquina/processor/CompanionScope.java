package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.processor.gen.Written;
import io.github.graphmaquina.processor.model.ElementNames;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Refuses, as {@code SG603}, a facade or a set whose generated companion would write a name that the companion's
 * own scope takes, and says so of a companion already written when a type that appears later takes one.
 *
 * <p>A qualified name starts with a package. Inside the companion's body, a type of that simple name hides the
 * package wherever the name heads one: a member type the companion declares or inherits, the companion itself, a
 * type it names by its simple name, a type of the companion's package, or a type of {@code java.lang}. A field of
 * that name obscures the package only where an expression reads the name, where the companion calls or reads a
 * member of the type or an annotation value names an enum constant (JLS 6.5.2); in a type position, such as a
 * parameter type, a class literal or a cast, a field takes nothing (JLS 6.5.4.1). The fields that count are a
 * constant the facade or the set declares or inherits, and a field the companion declares under a name it cannot
 * choose, such as a machine companion's {@code KEY}. No spelling of a qualified name gets past either. The
 * companion's imports are outside the scope of all of these, so only the names its body writes count.</p>
 *
 * <p>The qualified name of a type of the unnamed package starts instead with the top-level type it is or is nested
 * in, which the companion, generated in the unnamed package as well, sees as a type of its own package. A member
 * type, a type of another package that the companion names by its simple name, or the companion's own name takes
 * that top-level type's name in the same way, and a field does where an expression reads it; the type has no other
 * name.</p>
 *
 * <p>Any other simple name the companion writes for a type resolves to that type, since the generators choose it
 * so, but a field of that name takes it where an expression reads it all the same.</p>
 *
 * <p>The types of the companion's package include the companions this processor reserves there, in the round that
 * checks the companion or an earlier one, though they are not written yet, and the companion of a refused declaration
 * never is. A companion reserved in a later round is checked against the companions of its package written before it,
 * and refused where its facade or set is declared when it would take a name one of them writes. A type that another
 * processor generates into the package, in the round that writes the companion or a later one, can still take such a
 * name. The companion is written by then, and from then on the name means that type in it, which javac may refuse, as
 * it refuses a class named like a package the companion writes, or may not, as it accepts an annotation type named
 * {@code Override} in place of {@code java.lang.Override}. The next call of the processor reports, at the companion's
 * facade or set, which name the type took. A type generated in the last round, the one whose {@code processingOver()}
 * is true, is not checked: no call of the processor follows that round.</p>
 *
 * <p>What takes a name is a declaration of the build, a type, member type or constant of the author's or of a
 * library the facade or the set extends, a companion named after a facade or a set, or a type another processor
 * generates, or something fixed: the companion's own {@code KEY} and {@code Builder}, the library and JDK types it
 * names, and {@code java.lang}. Each diagnostic names what takes the name, and what the author can rename to free
 * it:</p>
 * <ul>
 *   <li>for the name of a package, or of a top-level type of the unnamed package: that package or type, and also
 *       what takes the name when that is a type of the package other than a companion, a member type the companion
 *       inherits, a constant, a type of a later round, or the facade or set whose companion would take it;</li>
 *   <li>for a simple name an expression reads and a field takes: that field when it is a constant, and otherwise
 *       the type whose name it is;</li>
 *   <li>for the simple name of a {@code java.lang} type that a type of a later round takes, or that a companion
 *       reserved in a later round would take: that type, or that companion's facade or set.</li>
 * </ul>
 */
final class CompanionScope {

    private final Elements elements;
    private final Diagnostics diagnostics;
    private final Map<TypeName, TypeElement> companions;
    private final Map<PackageName, List<WrittenCompanion>> written = new LinkedHashMap<>();
    private final Set<TakenName> reported = new HashSet<>();

    /**
     * {@code companions} maps the qualified name of every companion the processor reserves in this compilation to
     * the facade or the set it is for; the processor reserves the names of a round's companions before it checks
     * any of them.
     */
    CompanionScope(Elements elements, Diagnostics diagnostics, Map<TypeName, TypeElement> companions) {
        this.elements = elements;
        this.diagnostics = diagnostics;
        this.companions = companions;
    }

    /** What a name of the companion's scope stands for, named after its constant: {@code the member type}. */
    private enum Subject {
        PACKAGE, TYPE, MEMBER_TYPE, COMPANION, CONSTANT, FIELD;

        private String label() {
            return name().toLowerCase(Locale.ROOT).replace('_', ' ');
        }

        String describe(SpelledName name) {
            return "the " + label() + " " + name;
        }

        String describe(SimpleName name) {
            return describe(new SpelledName(name.value()));
        }

        String describe(TypeName name) {
            return describe(SpelledName.of(name));
        }

        /** What frees the name of a subject the diagnostic has named already. */
        String describeRemedy() {
            return describeRename("that " + label());
        }
    }

    /** Where the companion reads a name that something else takes, named after its constant. */
    private enum Place {
        /** Anywhere in its body. */
        SCOPE,
        /** Only where an expression reads it. */
        EXPRESSIONS;

        /** Says, after what the companion writes, that {@code name} is read here. */
        String describe(SimpleName name) {
            return ", but in its " + name().toLowerCase(Locale.ROOT) + " " + name;
        }
    }

    /** What the companion means by the first identifier of a qualified name it writes. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Head {
        PACKAGE(Subject.PACKAGE),
        UNNAMED_PACKAGE_TYPE(Subject.TYPE);

        private final Subject subject;

        /** Says, after what takes {@code name}, what it no longer means, up to the remedy. */
        String describeLost(SimpleName name) {
            return switch (this) {
                case PACKAGE -> ", not a package: ";
                case UNNAMED_PACKAGE_TYPE -> ", not " + subject.describe(name) + " of the unnamed package: ";
            };
        }

        /** What the author can rename: what {@code taker} names or what {@code name} meant, or the latter alone. */
        String describeRemedy(Taker taker, SimpleName name) {
            String meant = subject.describe(name);
            return taker.remedy().map((String remedy) -> remedy + " or " + meant)
                    .orElseGet(() -> describeRename(meant));
        }
    }

    /** What takes a name in the companion's scope, and what the author can rename to free it, empty when nothing. */
    private record Taker(String description, Optional<String> remedy) {

        Taker(String description) {
            this(description, Optional.empty());
        }
    }

    /** A companion already written and the type of a later round that took a name from it, reported once. */
    private record TakenName(TypeName companion, TypeName type) { }

    /**
     * A companion already written: its qualified name, the qualified name of the facade or set it is for, and what
     * it writes. The facade or set is kept by name and looked up again when a later round reports against it.
     */
    private record WrittenCompanion(TypeName name, TypeName declaration, Written written) {

        /**
         * What this companion writes whose first identifier a top-level type of its package named {@code simple}
         * would take: a qualified name starting with the package {@code simple}, or the {@code java.lang} type it
         * writes by that simple name, which a type of its package hides. Nothing else it writes can be taken by a
         * type that appears later: an import hides such a type, a member type hides it as well, and a type of its
         * own package cannot be declared twice.
         */
        Optional<String> describeTakenBy(SimpleName simple) {
            if (written.roots().containsKey(simple)) {
                return Optional.of(written.roots().get(simple).value());
            }
            TypeName type = written.simpleNames().get(simple);
            return PackageName.JAVA_LANG.type(simple).equals(type)
                    ? Optional.of(describeImported(type, simple)) : Optional.empty();
        }

        /**
         * Refuses {@code taker}, which now takes {@code simple} from what this companion writes, as
         * {@link #describeTakenBy} words it; {@code taker} says what the name means from now on, and has a remedy.
         */
        String describeRefusal(SimpleName simple, Taker taker) {
            return describeCompanion(name.simpleName(), declaration) + ", written in an earlier round, writes "
                    + describeTakenBy(simple).orElseThrow() + Place.SCOPE.describe(simple) + " " + taker.description()
                    + (written.roots().containsKey(simple)
                            ? Head.PACKAGE.describeLost(simple) + Head.PACKAGE.describeRemedy(taker, simple)
                            : ": " + taker.remedy().orElseThrow());
        }
    }

    /** {@code the companion <simple name> of <declaration>}, as a diagnostic names it. */
    private static String describeCompanion(SimpleName companion, TypeName declaration) {
        return Subject.COMPANION.describe(companion) + " of " + declaration;
    }

    private static String describeRename(String subjectText) {
        return "rename " + subjectText;
    }

    /** {@code type} where the companion writes it as {@code simple}. */
    private static String describeImported(TypeName type, SimpleName simple) {
        return Subject.TYPE.describe(type) + " as " + simple;
    }

    /**
     * Notes that the companion {@code name} of {@code declaration} was written, writing what {@code written} holds,
     * so that a type of its package that a later round brings is checked against it.
     */
    void wrote(TypeName name, TypeElement declaration, Written written) {
        this.written.computeIfAbsent(ElementNames.packageOf(declaration), (PackageName owner) -> new ArrayList<>())
                .add(new WrittenCompanion(name, ElementNames.type(declaration), written));
    }

    /**
     * Whether the companion {@code name} that this round reserves for {@code declaration} takes no name from a
     * companion of its package written in an earlier round; {@code SG603} at {@code declaration} otherwise, whose
     * companion is not written yet.
     */
    boolean admitsLater(TypeElement declaration, TypeName name) {
        SimpleName simple = name.simpleName();
        boolean admitted = true;
        for (WrittenCompanion earlier : earlier(ElementNames.packageOf(declaration))) {
            if (earlier.describeTakenBy(simple).isPresent()) {
                Taker taker = new Taker("would name " + Subject.COMPANION.describe(name) + " of "
                        + declaration.getQualifiedName() + ", which this round reserves",
                        Optional.of(describeRename(declaration.getQualifiedName().toString())));
                diagnostics.error(DiagnosticCode.SG603, earlier.describeRefusal(simple, taker), declaration);
                admitted = false;
            }
        }
        return admitted;
    }

    /**
     * {@code SG603} at the facade or set of every companion already written whose package now holds a top-level
     * type, other than a companion of this processor, that takes a name the companion writes. No lookup found such
     * a type when the companion was checked, so it is new since: another processor generated it, or javac has since
     * read the file that declares it as an auxiliary class. The companion is written already and the name means
     * that type in it now, whether javac refuses that or not, so this says so, once. It looks up, in the package
     * itself, each name the companion writes that such a type could take, as {@link #topLevelType} looks it up,
     * rather than searching a round's root elements: once a type a round brings breaks a source of the
     * compilation, javac may run only the last round next, whose root elements are empty. A type generated in that
     * last round is never seen: no call of the processor follows it.
     */
    void checkLaterTypes() {
        for (Map.Entry<PackageName, List<WrittenCompanion>> ofPackage : written.entrySet()) {
            for (WrittenCompanion earlier : ofPackage.getValue()) {
                TypeElement declaration = elements.getTypeElement(earlier.declaration().value());
                Set<SimpleName> names = new LinkedHashSet<>(earlier.written().roots().keySet());
                names.addAll(earlier.written().simpleNames().keySet());
                for (SimpleName simple : names) {
                    if (earlier.describeTakenBy(simple).isEmpty()) {
                        continue;
                    }
                    TypeElement type = topLevelType(ofPackage.getKey(), simple);
                    if (type == null || companions.containsKey(ElementNames.type(type))
                            || !reported.add(new TakenName(earlier.name(), ElementNames.type(type)))) {
                        continue;
                    }
                    Taker taker = new Taker("now names " + Subject.TYPE.describe(ElementNames.type(type))
                            + ", new in a later round", Optional.of(Subject.TYPE.describeRemedy()));
                    diagnostics.error(DiagnosticCode.SG603, earlier.describeRefusal(simple, taker), declaration);
                }
            }
        }
    }

    /** The companions of the package {@code packageName} written so far. */
    private List<WrittenCompanion> earlier(PackageName packageName) {
        return written.getOrDefault(packageName, List.of());
    }

    /**
     * Whether the companion {@code companion} of {@code declaration}, a facade or a set, can write what
     * {@code written} holds; {@code SG603} at {@code declaration} for each name its scope takes otherwise.
     * {@code memberTypes} are the simple names of the member types the companion declares itself, and
     * {@code fields} the names of the fields it declares that it does not choose.
     */
    boolean admits(TypeElement declaration, SimpleName companion, Set<SimpleName> memberTypes,
                   Set<VariableName> fields, Written written) {
        Map<SimpleName, Taker> types = types(declaration, companion, memberTypes, written);
        Map<SimpleName, Taker> packageTypes = packageTypes(declaration, written.roots().keySet());
        Map<SimpleName, Taker> variables = variables(declaration, companion, fields);
        String prefix = describeCompanion(companion, ElementNames.type(declaration)) + " writes ";
        boolean packages = admitsPackages(declaration, written, prefix, List.of(types, packageTypes), variables);
        boolean unnamed = admitsUnnamedPackageTypes(declaration, written, prefix, types, variables);
        boolean simpleNames = admitsSimpleNames(declaration, written, prefix, variables);
        return packages && unnamed && simpleNames;
    }

    /**
     * Whether no package that heads a qualified name in {@code written} is taken: {@code SG603} at
     * {@code declaration} for each that a type of {@code typeScopes} or of {@code java.lang} takes, or else that a
     * field of {@code variables} takes where an expression reads it. Each diagnostic starts with {@code prefix}.
     */
    private boolean admitsPackages(TypeElement declaration, Written written, String prefix,
                                   List<Map<SimpleName, Taker>> typeScopes, Map<SimpleName, Taker> variables) {
        boolean admitted = true;
        for (Map.Entry<SimpleName, TypeName> root : written.roots().entrySet()) {
            SimpleName name = root.getKey();
            Taker taker = first(name, typeScopes);
            if (taker == null && topLevelType(PackageName.JAVA_LANG, name) != null) {
                taker = new Taker(Subject.TYPE.describe(PackageName.JAVA_LANG.type(name)));
            }
            if (taker != null) {
                refuse(declaration, prefix + root.getValue(), Place.SCOPE, name, taker, Head.PACKAGE);
                admitted = false;
            } else if (written.expressions().containsKey(name) && variables.containsKey(name)) {
                refuse(declaration, prefix + written.expressions().get(name), Place.EXPRESSIONS, name,
                        variables.get(name), Head.PACKAGE);
                admitted = false;
            }
        }
        return admitted;
    }

    /**
     * {@code SG603} at {@code declaration}, whose companion writes what {@code writtenText} says: at {@code place},
     * {@code name}, which it means as {@code head}, names {@code taker} instead.
     */
    private void refuse(TypeElement declaration, String writtenText, Place place, SimpleName name, Taker taker,
                        Head head) {
        diagnostics.error(DiagnosticCode.SG603, writtenText + place.describe(name) + " names " + taker.description()
                + head.describeLost(name) + head.describeRemedy(taker, name), declaration);
    }

    /**
     * Whether no top-level type of the unnamed package that heads a qualified name in {@code written} is taken:
     * {@code SG603} at {@code declaration} for each that a type of {@code types} takes, or else that a field of
     * {@code variables} takes where an expression reads it. Each diagnostic starts with {@code prefix}.
     */
    private boolean admitsUnnamedPackageTypes(TypeElement declaration, Written written, String prefix,
                                              Map<SimpleName, Taker> types, Map<SimpleName, Taker> variables) {
        boolean admitted = true;
        for (Map.Entry<SimpleName, TypeName> root : written.typeRoots().entrySet()) {
            SimpleName name = root.getKey();
            if (types.containsKey(name)) {
                refuse(declaration, prefix + root.getValue(), Place.SCOPE, name, types.get(name),
                        Head.UNNAMED_PACKAGE_TYPE);
                admitted = false;
            } else if (written.expressions().containsKey(name) && variables.containsKey(name)) {
                refuse(declaration, prefix + written.expressions().get(name), Place.EXPRESSIONS, name,
                        variables.get(name), Head.UNNAMED_PACKAGE_TYPE);
                admitted = false;
            }
        }
        return admitted;
    }

    /**
     * Whether no simple name {@code written} holds for a type is taken where an expression reads it: {@code SG603}
     * at {@code declaration} for each that a field of {@code variables} takes. Each diagnostic starts with
     * {@code prefix}.
     */
    private boolean admitsSimpleNames(TypeElement declaration, Written written, String prefix,
                                      Map<SimpleName, Taker> variables) {
        boolean admitted = true;
        for (Map.Entry<SimpleName, TypeName> simple : written.simpleNames().entrySet()) {
            Taker taker = variables.get(simple.getKey());
            if (taker != null && written.expressions().containsKey(simple.getKey())) {
                diagnostics.error(DiagnosticCode.SG603,
                        prefix + describeImported(simple.getValue(), simple.getKey())
                        + Place.EXPRESSIONS.describe(simple.getKey()) + " names " + taker.description() + ": "
                        + taker.remedy().orElseGet(() -> describeRename(Subject.TYPE.describe(simple.getValue()))),
                        declaration);
                admitted = false;
            }
        }
        return admitted;
    }

    /** What the first of {@code scopes} that holds {@code name} holds for it, {@code null} when none does. */
    private static Taker first(SimpleName name, List<Map<SimpleName, Taker>> scopes) {
        for (Map<SimpleName, Taker> scope : scopes) {
            if (scope.containsKey(name)) {
                return scope.get(name);
            }
        }
        return null;
    }

    /**
     * Every type of the companion's scope that is not a top-level type of the author's in its package, by simple
     * name and with what declares it: the companion itself; the types it writes by their simple name, which it
     * imports, takes from {@code java.lang} or inherits; the member types it inherits from {@code declaration};
     * and the member types it declares itself. Where two share a name, the later one hides the earlier one.
     */
    private Map<SimpleName, Taker> types(TypeElement declaration, SimpleName companion, Set<SimpleName> memberTypes,
                                         Written written) {
        PackageName owner = ElementNames.packageOf(declaration);
        Map<SimpleName, Taker> types = new LinkedHashMap<>();
        types.put(companion, new Taker(Subject.COMPANION.describe(companion) + " itself"));
        for (Map.Entry<SimpleName, TypeName> simple : written.simpleNames().entrySet()) {
            if (!simple.getValue().equals(owner.type(simple.getKey()))) {
                types.put(simple.getKey(), new Taker(Subject.TYPE.describe(simple.getValue())));
            }
        }
        for (TypeElement member : ElementFilter.typesIn(elements.getAllMembers(declaration))) {
            types.put(ElementNames.simple(member), renamed(Subject.MEMBER_TYPE,
                    SpelledName.of(ElementNames.type(member))));
        }
        for (SimpleName member : memberTypes) {
            types.put(member, declared(Subject.MEMBER_TYPE, companion, member));
        }
        return types;
    }

    /** What the author declares as {@code subject} by the name {@code name}, and can rename. */
    private static Taker renamed(Subject subject, SpelledName name) {
        return new Taker(subject.describe(name), Optional.of(subject.describeRemedy()));
    }

    /** What {@code companion} declares itself as {@code subject}, which nobody can rename. */
    private static Taker declared(Subject subject, SimpleName companion, SimpleName member) {
        return new Taker(subject.describe(new SpelledName(companion.value()).select(member))
                + " the companion declares");
    }

    /**
     * Each of the simple names {@code names} that a top-level type of the package of {@code declaration} takes,
     * with that type's qualified name, and each that a companion the processor reserves in that package takes,
     * with what the companion is for. Each name is looked up alone, as {@link #topLevelType} looks it up, never by
     * listing the package.
     */
    private Map<SimpleName, Taker> packageTypes(TypeElement declaration, Set<SimpleName> names) {
        PackageElement own = elements.getPackageOf(declaration);
        Map<SimpleName, Taker> types = new LinkedHashMap<>();
        for (SimpleName name : names) {
            TypeElement type = topLevelType(ElementNames.packageOf(own), name);
            if (type != null) {
                types.put(name, renamed(Subject.TYPE, SpelledName.of(ElementNames.type(type))));
            }
        }
        for (Map.Entry<TypeName, TypeElement> companion : companions.entrySet()) {
            SimpleName name = companion.getKey().simpleName();
            if (names.contains(name) && elements.getPackageOf(companion.getValue()).equals(own)) {
                types.put(name, new Taker(Subject.COMPANION.describe(companion.getKey())
                        + " this processor reserves for " + companion.getValue().getQualifiedName()));
            }
        }
        return types;
    }

    /**
     * The top-level type {@code simple} of the package {@code packageName}, or {@code null} when the lookup below
     * finds none. The lookup by qualified name finds such a type wherever javac finds it when it resolves
     * {@code simple} as a type of that package: among the sources it compiles, on the source path or on the class
     * path. A type declared in a source file named after another type, an auxiliary class, is found only once
     * javac has read that file, which may come after this lookup. The qualified name can also resolve to a member
     * type, when a class of the unnamed package is named like the first segment of the package and nests a type of
     * that canonical name; that is no type of the package, so it yields {@code null}. For a package of another
     * module, such as {@code java.lang}, a member type of that canonical name is answered even when the package has
     * a type of that name, which the lookup then misses. Unlike a listing of the package's members, the lookup does
     * not make javac read every file of the package that the source path holds, among them files the build leaves
     * out of the compilation.
     */
    private TypeElement topLevelType(PackageName packageName, SimpleName simple) {
        TypeElement type = elements.getTypeElement(packageName.type(simple).value());
        return type != null && type.getEnclosingElement() instanceof PackageElement owner
                && ElementNames.packageOf(owner).equals(packageName) ? type : null;
    }

    /**
     * The name of every field in the companion's scope that it does not choose, each with what declares it, as the
     * identifier it takes at the head of a name.
     */
    private Map<SimpleName, Taker> variables(TypeElement declaration, SimpleName companion,
                                             Set<VariableName> fields) {
        Map<SimpleName, Taker> variables = new LinkedHashMap<>();
        for (VariableElement field : ElementFilter.fieldsIn(elements.getAllMembers(declaration))) {
            SimpleName name = new SimpleName(field.getSimpleName().toString());
            variables.putIfAbsent(name, renamed(Subject.CONSTANT,
                    new SpelledName(field.getEnclosingElement().getSimpleName().toString()).select(name)));
        }
        for (VariableName field : fields) {
            SimpleName name = new SimpleName(field.value());
            variables.put(name, declared(Subject.FIELD, companion, name));
        }
        return variables;
    }
}
