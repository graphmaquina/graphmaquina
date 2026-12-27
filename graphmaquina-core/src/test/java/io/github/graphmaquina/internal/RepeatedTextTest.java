package io.github.graphmaquina.internal;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * Keeps every text of the production code in one file of its module. A text that two files need is the constant of an
 * enum, or what a method of the type it is about answers, so that no two copies can part. The rule RepeatedString of
 * {@code config/checkstyle/main.xml} refuses the copies inside one file; this test, those between files. Reads the
 * repository that the build names in {@code graphmaquina.repository}, and pins in its own tests what it finds.
 */
class RepeatedTextTest {

    /**
     * What joins two values and says nothing alone, as RepeatedString admits it too: punctuation with two letters at
     * most, one word after a space, or an article.
     */
    private static final Pattern GLUE = Pattern.compile("[^A-Za-z]*[A-Za-z]{0,2}[^A-Za-z]*"
            + "|[,;:')>]* [a-z]+( ['(<]?)?|, (and|but|which|or) |(the|an?) ");

    /** The texts that files of one module share by chance, each with what it means in them. */
    private static final Map<String, String> ADMITTED = new TreeMap<>(Map.of(
            " and by ", "two sentences, on a name that two declarations claim and on a machine declared twice",
            " cannot name ", "two sentences, on what a generated file and what an annotation cannot name",
            " generated for ", "two sentences, on a type and on the host of a member",
            ", not of ", "two sentences, on the host of a property and on the machine of a pair",
            ".class", "a class literal in generated Java, and the extension of a file",
            "package ", "a statement in generated Java, and the words of a message",
            "initial", "the role of a state in a message, and a node of a DOT diagram",
            "none", "the value of an option of javac, and a list of directories without any",
            "null", "an identity that prints as null, and a state that is not set",
            "watch", "a node of a DOT diagram, and a word of the log"));

    @Test
    void noTextIsInTwoFilesOfAModule() throws IOException {
        Set<String> found = new TreeSet<>();
        Path repository = Path.of(System.getProperty("graphmaquina.repository"));
        try (Stream<Path> modules = Files.list(repository)) {
            for (Path sources : modules.map((Path module) -> module.resolve("src/main/java"))
                    .filter(Files::isDirectory).sorted().toList()) {
                repeated(parse(sources)).forEach((String text, Set<String> files) ->
                        found.add(ADMITTED.containsKey(text) ? text : "'" + text + "' is in " + files));
            }
        }
        assertEquals(ADMITTED.keySet(), found, "write the text once, or, if the files mean different things by it, say"
                + " so in ADMITTED; a text there that is no longer in two files has to go");
    }

    @Test
    void aTextInTwoFilesIsFoundAndOneInASingleFileIsNot() {
        assertEquals(Map.of("the machine ", Set.of("A.java", "B.java")), repeated(Map.of(
                "A.java", Set.of("the machine ", "the guard "), "B.java", Set.of("the machine ", "the action "))));
    }

    @Test
    void whatOnlyJoinsTwoValuesIsNoText() {
        Set<String> glue = Set.of("", ": ", "\n", "->", " in ", " twice", ", and ", "the ",
                "' is '", "a");
        assertEquals(Map.of(), repeated(Map.of("A.java", glue, "B.java", glue)));
        Set<String> texts = Set.of("the machine ", "NEW", " is not ", "key");
        assertEquals(texts, repeated(Map.of("A.java", texts, "B.java", texts)).keySet());
    }

    @Test
    void theNameOfANullCheckedVariableAndTheArgumentOfAnAnnotationAreNotRead() throws IOException {
        assertEquals(Set.of("other", "read"), texts("""
                @Deprecated(since = "annotated")
                class A {
                    void run(Object key, Object value) {
                        java.util.Objects.requireNonNull(key, "key");
                        java.util.Objects.requireNonNull(value, "other");
                        run("read", null);
                    }
                }
                """));
    }

    /** The texts that more than one file of {@code textsByFile} holds, each with those files. */
    private static Map<String, Set<String>> repeated(Map<String, Set<String>> textsByFile) {
        Map<String, Set<String>> filesByText = new TreeMap<>();
        textsByFile.forEach((String file, Set<String> texts) -> texts.stream()
                .filter((String text) -> !GLUE.matcher(text).matches())
                .forEach((String text) -> filesByText.computeIfAbsent(text, (String key) -> new TreeSet<>())
                        .add(file)));
        filesByText.values().removeIf((Set<String> files) -> files.size() < 2);
        return filesByText;
    }

    /** The texts of every source below {@code sources}, by the name of its file. */
    private static Map<String, Set<String>> parse(Path sources) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (Stream<Path> files = Files.walk(sources);
             StandardJavaFileManager manager = compiler.getStandardFileManager(null, null, UTF_8)) {
            List<Path> java = files.filter((Path file) -> file.toString().endsWith(".java")).toList();
            return read(compiler, manager.getJavaFileObjectsFromPaths(java)).entrySet().stream()
                    .collect(Collectors.toMap((Map.Entry<URI, Set<String>> file) ->
                            sources.relativize(Path.of(file.getKey())).toString(), Map.Entry::getValue));
        }
    }

    private static Set<String> texts(String source) throws IOException {
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///A.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        return read(ToolProvider.getSystemJavaCompiler(), List.of(file)).get(file.toUri());
    }

    private static Map<URI, Set<String>> read(JavaCompiler compiler, Iterable<? extends JavaFileObject> files)
            throws IOException {
        JavacTask task = (JavacTask) compiler.getTask(null, null, null, List.of("-proc:none"), null, files);
        Map<URI, Set<String>> textsByFile = new TreeMap<>();
        for (CompilationUnitTree unit : task.parse()) {
            TextReader reader = new TextReader();
            reader.scan(unit, null);
            textsByFile.put(unit.getSourceFile().toUri(), reader.texts);
        }
        return textsByFile;
    }

    /** Collects the String literals of a source, but for those of an annotation and the name a null check repeats. */
    private static final class TextReader extends TreeScanner<Void, Void> {

        private final Set<String> texts = new TreeSet<>();

        @Override
        public Void visitLiteral(LiteralTree literal, Void unused) {
            if (literal.getValue() instanceof String text) {
                texts.add(text);
            }
            return null;
        }

        @Override
        public Void visitAnnotation(AnnotationTree annotation, Void unused) {
            return null;
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
            List<? extends ExpressionTree> arguments = call.getArguments();
            boolean nullCheck = call.getMethodSelect().toString().endsWith("requireNonNull") && arguments.size() == 2;
            if (nullCheck && arguments.get(1) instanceof LiteralTree name
                    && arguments.get(0).toString().equals(name.getValue())) {
                return null;
            }
            return super.visitMethodInvocation(call, unused);
        }
    }
}
