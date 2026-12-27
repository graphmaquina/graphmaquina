package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import io.github.graphmaquina.codegen.fixture.Jdk;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacOption;
import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticListener;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link MirrorTypeUses} and {@link TreeTypeUses} read every kind of type to the same use and spell it
 * the same, with no type annotation in either. The types are fields of one source: the mirror of an annotated one
 * carries its annotations on every JDK there, while the mirror of a class file carries them only on recent ones.
 */
class TypeUsesTest {

    private static final TypeName TYPES = new TypeName("p.Types");
    private static final TypeParameterName T = new TypeParameterName("T");
    private static final TypeParameterKey KEY_OF_T = new TypeParameterKey(new TypeParameterKey.OfType(TYPES), 0);
    private static final TypeUse USE_OF_T = new TypeUse.Variable(T, KEY_OF_T);

    private static final TypeName MAP = new TypeName("java.util.Map");

    @Test
    void readsAPrimitiveWithoutItsAnnotations() throws IOException {
        Map<TypeKind, String> primitives = Map.of(TypeKind.BOOLEAN, "boolean", TypeKind.BYTE, "byte",
                TypeKind.SHORT, "short", TypeKind.INT, "int", TypeKind.LONG, "long", TypeKind.CHAR, "char",
                TypeKind.FLOAT, "float", TypeKind.DOUBLE, "double");
        for (Map.Entry<TypeKind, String> primitive : primitives.entrySet()) {
            TypeUse.Primitive use = new TypeUse.Primitive(primitive.getKey());
            assertReads(primitive.getValue(), use, primitive.getValue());
            assertReads("@p.Mark " + primitive.getValue(), use, primitive.getValue());
        }
    }

    @Test
    void readsAnArrayAsItsComponentWithBrackets() throws IOException {
        TypeUse.Array ints = new TypeUse.Array(new TypeUse.Primitive(TypeKind.INT));

        assertReads("int[]", ints, "int[]");
        assertReads("@p.Mark int @p.Mark []", ints, "int[]");
        assertReads("java.lang.String[][]", new TypeUse.Array(new TypeUse.Array(declared(Jdk.STRING))),
                "java.lang.String[][]");
        assertReads("T[]", new TypeUse.Array(USE_OF_T), "T[]");
    }

    @Test
    void readsADeclaredTypeWithItsArguments() throws IOException {
        assertReads("java.lang.@p.Mark String", declared(Jdk.STRING), "java.lang.String");
        assertReads("java.util.Map<java.lang.String, java.util.List<@p.Mark T>>",
                declared(MAP, declared(Jdk.STRING),
                declared(Jdk.LIST, USE_OF_T)),
                "java.util.Map<java.lang.String, java.util.List<T>>");
        assertReads("@p.Mark T", USE_OF_T, "T");
    }

    @Test
    void readsAWildcardWithItsBound() throws IOException {
        TypeUse number = declared(new TypeName("java.lang.Number"));

        assertReads("java.util.List<?>", declared(Jdk.LIST, TypeUse.Wildcard.unbounded()),
                "java.util.List<?>");
        assertReads("java.util.List<? extends java.lang.Number>",
                declared(Jdk.LIST, new TypeUse.Wildcard(Optional.of(number), Optional.empty())),
                "java.util.List<? extends java.lang.Number>");
        assertReads("java.util.List<@p.Mark ? super java.lang.@p.Mark Number>",
                declared(Jdk.LIST, new TypeUse.Wildcard(Optional.empty(), Optional.of(number))),
                "java.util.List<? super java.lang.Number>");
    }

    /** The class path of a consumer can lack a type that a library names: it is read by its name all the same. */
    @Test
    void readsATypeThatIsMissingWithoutItsAnnotations() throws IOException {
        Read read = read("p.@p.Mark Gone");

        assertEquals(declared(new TypeName("p.Gone")), read.mirrorUse());
        assertEquals("p.Gone", read.mirrorSpelling());
    }

    /** The owner of an inner type keeps its arguments in the use, where the generator substitutes them. */
    @Test
    void readsTheOwnerOfAnInnerType() throws IOException {
        Read read = read("p.Types.Box<java.lang.String>.Item");
        TypeUse expected = new TypeUse.Declared(new SpelledName("p.Types.Box.Item"), List.of(),
                Optional.of(declared(new TypeName("p.Types.Box"), declared(Jdk.STRING))));

        assertEquals(expected, read.mirrorUse());
        assertEquals(expected, read.treeUse());
        assertEquals(new RenderedType("p.Types.Box<java.lang.String>.Item"), expected.render());
    }

    /**
     * Reads {@code typeSource} both ways: each gives {@code use}, which renders as {@code spellingText}, as
     * each spells it.
     */
    private static void assertReads(String typeSource, TypeUse use, String spellingText) throws IOException {
        Read read = read(typeSource);

        assertEquals(use, read.mirrorUse(), typeSource);
        assertEquals(use, read.treeUse(), typeSource);
        assertEquals(new RenderedType(spellingText), use.render(), typeSource);
        assertEquals(spellingText, read.mirrorSpelling(), typeSource);
        assertEquals(spellingText, read.treeSpelling(), typeSource);
    }

    /** Compiles a class with one field of the type {@code typeSource} in memory and reads that field's mirror and its tree. */
    private static Read read(String typeSource) throws IOException {
        DiagnosticListener<JavaFileObject> silent = (Diagnostic<? extends JavaFileObject> diagnostic) -> { };
        JavacTask task = (JavacTask) ToolProvider.getSystemJavaCompiler().getTask(null, null, silent,
                JavacOption.line(List.of(JavacOption.NO_PROCESSING)), null, List.of(source(new TypeName("p.Mark"), """
                        package p;
                        @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)
                        public @interface Mark {}
                        """), source(TYPES, """
                        package p;
                        public class Types<T> {
                            public static class Box<E> { public class Item {} }
                            %s field;
                        }
                        """.formatted(typeSource))));
        Iterable<? extends CompilationUnitTree> units = task.parse();
        task.analyze();
        TypeElement types = task.getElements().getTypeElement(TYPES.value());
        VariableElement field = ElementFilter.fieldsIn(types.getEnclosedElements()).get(0);
        return new Read(field.asType(), fieldType(units));
    }

    private static Tree fieldType(Iterable<? extends CompilationUnitTree> units) {
        CompilationUnitTree last = null;
        for (CompilationUnitTree unit : units) {
            last = unit;
        }
        ClassTree types = assertInstanceOf(ClassTree.class, last.getTypeDecls().get(0));
        List<? extends Tree> members = types.getMembers();
        return assertInstanceOf(VariableTree.class, members.get(members.size() - 1)).getType();
    }

    private static JavaFileObject source(TypeName name, String text) {
        URI uri = URI.create("string:///" + name.value().replace('.', '/') + JavaFileObject.Kind.SOURCE.extension);
        return new SimpleJavaFileObject(uri, JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return text;
            }
        };
    }

    private static TypeUse declared(TypeName name, TypeUse... arguments) {
        return new TypeUse.Declared(SpelledName.of(name), List.of(arguments), Optional.empty());
    }

    /** One type as the compiler gives it: resolved, and as its source writes it. */
    private record Read(TypeMirror mirror, Tree tree) {

        TypeUse mirrorUse() {
            return MirrorTypeUses.use(mirror, new HashSet<>());
        }

        String mirrorSpelling() {
            return MirrorTypeUses.spelled(mirror).value();
        }

        TypeUse treeUse() {
            return TreeTypeUses.type(tree, Map.of(T, KEY_OF_T));
        }

        String treeSpelling() {
            return TreeTypeUses.spelled(tree).value();
        }
    }
}
