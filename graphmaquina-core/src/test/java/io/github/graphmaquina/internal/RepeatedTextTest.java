package io.github.graphmaquina.internal;

import static io.github.graphmaquina.fixtures.Repository.PRODUCTION;
import static io.github.graphmaquina.fixtures.Repository.TESTS;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import io.github.graphmaquina.fixtures.Repository;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.lang.model.element.Modifier;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * Keeps every text of the production code in one file of its module. A text that two files need is the constant of an
 * enum, or what a method of the type it is about answers, so that no two copies can part. The rule RepeatedString of
 * {@code config/checkstyle/main.xml} refuses the copies inside one file; this test, those between files. In the test
 * code it refuses a constant or a typed name that two files of a module make alike, a text of two words or more in a
 * second file, and the second copy of any text in one file, but for the texts of an assertion, which say what is
 * expected and stay written out. Reads the repository that the build names in {@code graphmaquina.repository}, and pins in its own tests
 * what it finds.
 */
class RepeatedTextTest {

    /**
     * What joins two values and says nothing alone, as RepeatedString admits it too: punctuation, one word after a
     * space, or an article.
     */
    private static final Pattern GLUE = Pattern.compile("[^A-Za-z0-9]*"
            + "|[,;:')>]* [a-z]+( ['(<]?)?|, (and|but|which|or) |(the|an?) ");

    /** The texts that files of one module share by chance, each with what it means in them. */
    private static final Map<String, String> ADMITTED = new TreeMap<>(Map.of(
            " and by ", "what joins the two claims of a generated name, and the two declarations of a property",
            " generated for ", "what joins a type and its origin, and the name of a container and its host",
            ", not of ", "two sentences, on the host of a property and on the machine of a pair",
            ".class", "a class literal in generated Java, and the extension of a file",
            "package ", "a statement in generated Java, and the words of a message",
            "initial", "the role of a state in a message, and a node of a DOT diagram",
            "none", "the value of an option of javac, and a list of directories without any",
            "null", "an identity that prints as null, and a state that is not set",
            "watch", "a node of a DOT diagram, and a word of the log"));

    /** The constants that test files of one module declare alike by chance, each with what it means in them. */
    private static final Map<String, String> ADMITTED_CONSTANTS = new TreeMap<>(Map.of(
            "String \"a\"", "the identity of the first entity of a batch, and of a peer in MONDAY",
            "String \"c\"", "the identity of the third entity of a batch, and of a peer in FRIDAY"));

    /** The texts of two words or more that test files of one module write by chance, as in {@link #ADMITTED}. */
    private static final Map<String, String> ADMITTED_PHRASES = new TreeMap<>(Map.of(
            "not ready", "the reason of a guard, and the identity of a doc"));

    /**
     * The frozen copy of a former validator, which must stay as it was published for the tests that compare the live one
     * with it.
     */
    private static final Path FROZEN = Path.of("io/github/graphmaquina/dsl/BaselineOutlineValidator.java");

    /** Two words with anything between them: what two test files seldom write by chance, as they do {@code first}. */
    private static final Pattern PHRASE = Pattern.compile("[A-Za-z]{2,}[^A-Za-z]+[A-Za-z]{2,}");

    /** The files of the texts that the tests of the rule give. */
    private static final Path ONE_FILE = Path.of("A.java");
    private static final Path OTHER_FILE = Path.of("B.java");

    /** The start of the call of an assertion, or of a chain that one starts, maybe with the name of its class. */
    private static final Pattern ASSERTION = Pattern.compile("([A-Za-z]+\\.)*assert");

    @Test
    void noTextIsInTwoFilesOfAModule() throws IOException {
        assertOnlyAdmitted(ADMITTED, PRODUCTION, (TextReader texts) -> texts.written);
    }

    @Test
    void noConstantIsInTwoTestFilesOfAModule() throws IOException {
        assertOnlyAdmitted(ADMITTED_CONSTANTS, TESTS, (TextReader texts) -> texts.constants);
    }

    @Test
    void noPhraseIsInTwoTestFilesOfAModule() throws IOException {
        assertOnlyAdmitted(ADMITTED_PHRASES, TESTS, TextReader::phrases);
    }

    /** Asserts that {@code admitted} is all that two files or more of a module have in {@code texts}. */
    private static void assertOnlyAdmitted(Map<String, String> admitted, Path folder,
            Function<TextReader, Set<String>> texts) throws IOException {
        Set<String> found = new TreeSet<>();
        for (Path sources : modules(folder)) {
            Map<Path, Set<String>> read = new TreeMap<>();
            parse(sources).forEach((Path file, TextReader reader) -> read.put(file, texts.apply(reader)));
            repeated(read).forEach((String text, Set<Path> files) ->
                    found.add(admitted.containsKey(text) ? text : "'" + text + "' is in " + files));
        }
        assertEquals(admitted.keySet(), found, "write it once, or, if the files mean different things by it, admit it"
                + " here with what it means in them; what is admitted and no longer repeated has to go");
    }

    @Test
    void noTestFileWritesATextTwiceOutsideItsAssertions() throws IOException {
        List<String> found = new ArrayList<>();
        for (Path sources : modules(TESTS)) {
            Map<Path, TextReader> read = parse(sources);
            read.remove(FROZEN);
            read.forEach((Path file, TextReader texts) -> texts.copied()
                    .forEach((String text) -> found.add("'" + text + "' in " + file)));
        }
        assertEquals(List.of(), found, "write the text once, as a constant of an enum or as a typed name");
    }

    @Test
    void theSecondCopyOutsideTheAssertionsIsFound() throws IOException {
        assertEquals(Set.of("given"), read("""
                class A {
                    void run(String text) {
                        run("given"); run("once");
                        assertEquals("expected", "expected"); assertEquals("expected", "once");
                        assertThrows(Error.class, () -> run("given"));
                        assertThat(run()).has("chained").has("chained").has("chained");
                    }
                }
                """).copied());
    }

    @Test
    void aTextInTwoFilesIsFoundAndOneInASingleFileIsNot() {
        assertEquals(Map.of("the machine ", Set.of(ONE_FILE, OTHER_FILE)), repeated(Map.of(
                ONE_FILE, Set.of("the machine ", "the guard "), OTHER_FILE, Set.of("the machine ", "the action "))));
    }

    @Test
    void whatOnlyJoinsTwoValuesIsNoText() {
        Set<String> glue = Set.of("", ": ", "\n", "->", " in ", " twice", ", and ", "the ", "' is '");
        assertEquals(Map.of(), repeated(Map.of(ONE_FILE, glue, OTHER_FILE, glue)));
        Set<String> texts = Set.of("the machine ", "New", " is not ", "key", "a", "-1");
        assertEquals(texts, repeated(Map.of(ONE_FILE, texts, OTHER_FILE, texts)).keySet());
    }

    @Test
    void aConstantIsReadWithItsTypeAndAFieldOfAnObjectIsNot() throws IOException {
        assertEquals(Set.of("StateName new StateName(\"A\")", "String \"why\""), read("""
                class A {
                    static final StateName FIRST = new StateName("A");
                    private static final String REASON = "why";
                    static final int COUNT = 3;
                    private final String name = "field";
                }
                """).constants);
    }

    @Test
    void aPhraseHasTwoWordsAndIsGivenOutsideAnAssertion() throws IOException {
        assertEquals(Set.of("not yet", "fx.Docs"), read("""
                class A {
                    void run() {
                        run("not yet"); run("first"); run("fx.Docs"); run("b-1");
                        assertEquals("the whole line", run());
                    }
                }
                """).phrases());
    }

    @Test
    void theNameOfANullCheckedVariableAndTheArgumentOfAnAnnotationAreNotRead() throws IOException {
        assertEquals(Set.of("other", "read"), read("""
                @Deprecated(since = "annotated")
                class A {
                    void run(Object key, Object value) {
                        java.util.Objects.requireNonNull(key, "key");
                        java.util.Objects.requireNonNull(value, "other");
                        run("read", null);
                    }
                }
                """).written);
    }

    /** The folder {@code sources} of every module that has one. */
    private static List<Path> modules(Path sources) throws IOException {
        try (Stream<Path> modules = Files.list(Repository.root())) {
            return modules.map((Path module) -> module.resolve(sources)).filter(Files::isDirectory).sorted().toList();
        }
    }

    /** The texts that two files or more of {@code textsByFile} hold, each with those files. */
    private static Map<String, Set<Path>> repeated(Map<Path, Set<String>> textsByFile) {
        Map<String, Set<Path>> filesByText = new TreeMap<>();
        textsByFile.forEach((Path file, Set<String> texts) -> texts.stream()
                .filter((String text) -> !GLUE.matcher(text).matches())
                .forEach((String text) -> filesByText.computeIfAbsent(text, (String key) -> new TreeSet<>())
                        .add(file)));
        filesByText.values().removeIf((Set<Path> files) -> files.size() == 1);
        return filesByText;
    }

    /** The texts of every source below {@code sources}, by its file there. */
    private static Map<Path, TextReader> parse(Path sources) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (Stream<Path> files = Files.walk(sources);
             StandardJavaFileManager manager = compiler.getStandardFileManager(null, null, UTF_8)) {
            List<Path> java = files.filter((Path file) -> file.toString().endsWith(".java")).toList();
            return read(compiler, manager.getJavaFileObjectsFromPaths(java)).entrySet().stream()
                    .collect(Collectors.toMap((Map.Entry<URI, TextReader> file) ->
                            sources.relativize(Path.of(file.getKey())), Map.Entry::getValue,
                            (TextReader first, TextReader second) -> first, TreeMap::new));
        }
    }

    private static TextReader read(String source) throws IOException {
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///A.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        return read(ToolProvider.getSystemJavaCompiler(), List.of(file)).get(file.toUri());
    }

    private static Map<URI, TextReader> read(JavaCompiler compiler, Iterable<? extends JavaFileObject> files)
            throws IOException {
        JavacTask task = (JavacTask) compiler.getTask(null, null, null, List.of("-proc:none"), null, files);
        Map<URI, TextReader> textsByFile = new TreeMap<>();
        for (CompilationUnitTree unit : task.parse()) {
            TextReader reader = new TextReader();
            reader.scan(unit, null);
            textsByFile.put(unit.getSourceFile().toUri(), reader);
        }
        return textsByFile;
    }

    /**
     * Collects the String literals of a source, but for those of an annotation and the name a null check repeats, and
     * its constants made of a text, each as its type and its value.
     */
    private static final class TextReader extends TreeScanner<Void, Void> {

        private final Set<String> written = new TreeSet<>();
        private final Set<String> constants = new TreeSet<>();
        private final Map<String, Integer> countsOutsideAssertions = new TreeMap<>();
        private boolean asserting;

        /** The texts that the source writes more than once outside its assertions. */
        private Set<String> copied() {
            return countsOutsideAssertions.entrySet().stream()
                    .filter((Map.Entry<String, Integer> text) -> text.getValue() > 1)
                    .map(Map.Entry::getKey).filter((String text) -> !GLUE.matcher(text).matches())
                    .collect(Collectors.toCollection(TreeSet::new));
        }

        /** The texts of two words or more that the source writes outside its assertions. */
        private Set<String> phrases() {
            return countsOutsideAssertions.keySet().stream().filter(PHRASE.asPredicate())
                    .collect(Collectors.toCollection(TreeSet::new));
        }

        @Override
        public Void visitVariable(VariableTree variable, Void unused) {
            String value = String.valueOf(variable.getInitializer());
            if (variable.getModifiers().getFlags().contains(Modifier.STATIC) && value.contains("\"")) {
                constants.add(variable.getType() + " " + value);
            }
            return super.visitVariable(variable, unused);
        }

        @Override
        public Void visitNewClass(NewClassTree made, Void unused) {
            if (!asserting && made.getArguments().size() == 1 && made.getArguments().get(0) instanceof LiteralTree text
                    && text.getValue() instanceof String) {
                constants.add(made.getIdentifier() + " new " + made.getIdentifier() + "(" + text + ")");
            }
            return super.visitNewClass(made, unused);
        }

        @Override
        public Void visitLiteral(LiteralTree literal, Void unused) {
            if (literal.getValue() instanceof String text) {
                written.add(text);
                if (!asserting) {
                    countsOutsideAssertions.merge(text, 1, Integer::sum);
                }
            }
            return null;
        }

        @Override
        public Void visitAnnotation(AnnotationTree annotation, Void unused) {
            return null;
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
            if (isNullCheckOfItsName(call)) {
                return null;
            }
            return scanning(asserting || isAssertion(call), () -> super.visitMethodInvocation(call, unused));
        }

        /** Whether {@code call} is {@code requireNonNull(key, "key")}, for a variable of any name. */
        private static boolean isNullCheckOfItsName(MethodInvocationTree call) {
            List<? extends ExpressionTree> arguments = call.getArguments();
            return call.getMethodSelect().toString().endsWith("requireNonNull") && arguments.size() == 2
                    && arguments.get(1) instanceof LiteralTree name
                    && arguments.get(0).toString().equals(name.getValue());
        }

        /** Whether {@code call} is an assertion, or goes on with what {@code assertThat} started. */
        private static boolean isAssertion(MethodInvocationTree call) {
            return ASSERTION.matcher(call.getMethodSelect().toString()).lookingAt();
        }

        /** What an assertion runs is no text that it expects. */
        @Override
        public Void visitLambdaExpression(LambdaExpressionTree lambda, Void unused) {
            return scanning(false, () -> super.visitLambdaExpression(lambda, unused));
        }

        /** Runs {@code scan} on the inside of an assertion, or of none. */
        private Void scanning(boolean insideAssertion, Supplier<Void> scan) {
            boolean outer = asserting;
            asserting = insideAssertion;
            scan.get();
            asserting = outer;
            return null;
        }
    }
}
