package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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

    private static final TypeParameterKey T = new TypeParameterKey(new TypeParameterKey.OfType(new TypeName("p.Types")),
            0);

    @Test
    void readsAPrimitiveWithoutItsAnnotations() throws IOException {
        Map<String, String> types = new LinkedHashMap<>();
        for (String primitive : List.of("boolean", "byte", "short", "int", "long", "char", "float", "double")) {
            types.put(primitive, primitive);
            types.put("@p.Mark " + primitive, primitive);
        }

        for (Map.Entry<String, String> type : types.entrySet()) {
            assertReads(type.getKey(), new TypeUse.Primitive(TypeKind.valueOf(type.getValue()
                    .toUpperCase(Locale.ROOT))), type.getValue());
        }
    }

    @Test
    void readsAnArrayAsItsComponentWithBrackets() throws IOException {
        TypeUse.Array ints = new TypeUse.Array(new TypeUse.Primitive(TypeKind.INT));

        assertReads("int[]", ints, "int[]");
        assertReads("@p.Mark int @p.Mark []", ints, "int[]");
        assertReads("java.lang.String[][]", new TypeUse.Array(new TypeUse.Array(declared("java.lang.String"))),
                "java.lang.String[][]");
        assertReads("T[]", new TypeUse.Array(new TypeUse.Variable(new TypeParameterName("T"), T)), "T[]");
    }

    @Test
    void readsADeclaredTypeWithItsArguments() throws IOException {
        assertReads("java.lang.@p.Mark String", declared("java.lang.String"), "java.lang.String");
        assertReads("java.util.Map<java.lang.String, java.util.List<@p.Mark T>>",
                declared("java.util.Map", declared("java.lang.String"),
                declared("java.util.List", new TypeUse.Variable(new TypeParameterName("T"), T))),
                "java.util.Map<java.lang.String, java.util.List<T>>");
        assertReads("@p.Mark T", new TypeUse.Variable(new TypeParameterName("T"), T), "T");
    }

    @Test
    void readsAWildcardWithItsBound() throws IOException {
        TypeUse number = declared("java.lang.Number");

        assertReads("java.util.List<?>", declared("java.util.List", TypeUse.Wildcard.unbounded()),
                "java.util.List<?>");
        assertReads("java.util.List<? extends java.lang.Number>",
                declared("java.util.List", new TypeUse.Wildcard(Optional.of(number), Optional.empty())),
                "java.util.List<? extends java.lang.Number>");
        assertReads("java.util.List<@p.Mark ? super java.lang.@p.Mark Number>",
                declared("java.util.List", new TypeUse.Wildcard(Optional.empty(), Optional.of(number))),
                "java.util.List<? super java.lang.Number>");
    }

    /** The class path of a consumer can lack a type that a library names: it is read by its name all the same. */
    @Test
    void readsATypeThatIsMissingWithoutItsAnnotations() throws IOException {
        Read read = read("p.@p.Mark Gone");

        assertEquals(declared("p.Gone"), read.mirrorUse());
        assertEquals("p.Gone", read.mirrorSpelling());
    }

    /** The owner of an inner type keeps its arguments in the use, where the generator substitutes them. */
    @Test
    void readsTheOwnerOfAnInnerType() throws IOException {
        Read read = read("p.Types.Box<java.lang.String>.Item");
        TypeUse expected = new TypeUse.Declared(new SpelledName("p.Types.Box.Item"), List.of(),
                Optional.of(declared("p.Types.Box", declared("java.lang.String"))));

        assertEquals(expected, read.mirrorUse());
        assertEquals(expected, read.treeUse());
        assertEquals(new RenderedType("p.Types.Box<java.lang.String>.Item"), expected.render());
    }

    /** Reads {@code type} both ways: each gives {@code use}, which renders as {@code spelling}, as each spells it. */
    private static void assertReads(String type, TypeUse use, String spelling) throws IOException {
        Read read = read(type);

        assertEquals(use, read.mirrorUse(), type);
        assertEquals(use, read.treeUse(), type);
        assertEquals(new RenderedType(spelling), use.render(), type);
        assertEquals(spelling, read.mirrorSpelling(), type);
        assertEquals(spelling, read.treeSpelling(), type);
    }

    /** Compiles a class with one field of {@code type} in memory and reads that field's mirror and its tree. */
    private static Read read(String type) throws IOException {
        DiagnosticListener<JavaFileObject> silent = (Diagnostic<? extends JavaFileObject> diagnostic) -> { };
        JavacTask task = (JavacTask) ToolProvider.getSystemJavaCompiler().getTask(null, null, silent,
                List.of("-proc:none"), null, List.of(source("p.Mark", """
                        package p;
                        @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)
                        public @interface Mark {}
                        """), source("p.Types", """
                        package p;
                        public class Types<T> {
                            public static class Box<E> { public class Item {} }
                            %s field;
                        }
                        """.formatted(type))));
        Iterable<? extends CompilationUnitTree> units = task.parse();
        task.analyze();
        TypeElement types = task.getElements().getTypeElement("p.Types");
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

    private static JavaFileObject source(String name, String text) {
        URI uri = URI.create("string:///" + name.replace('.', '/') + JavaFileObject.Kind.SOURCE.extension);
        return new SimpleJavaFileObject(uri, JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return text;
            }
        };
    }

    private static TypeUse declared(String name, TypeUse... arguments) {
        return new TypeUse.Declared(new SpelledName(name), List.of(arguments), Optional.empty());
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
            return TreeTypeUses.type(tree, Map.of(new TypeParameterName("T"), T));
        }

        String treeSpelling() {
            return TreeTypeUses.spelled(tree).value();
        }
    }
}
