package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.lang.reflect.Method;
import java.util.List;
import java.util.StringJoiner;
import javax.annotation.processing.Processor;
import lombok.RequiredArgsConstructor;

/**
 * What several test files of this package write alike and no fixture owns: small sources, the texts of the shared
 * facades that a test replaces, the parameters a method of a facade is declared with, the options that run javac with
 * other processors, and the calls of the classes a test compiled.
 */
final class SharedParts {

    /** The states of a document that is only published. */
    static final String DOC_STATUS = """
            package fx;
            public enum DocStatus { DRAFT, PUBLISHED }
            """;

    /** The one change of a document that is only published. */
    static final String DOC_TRANSITION = """
            package fx;
            public enum DocTransition { PUBLISH }
            """;

    /** The states of a document that is reviewed, published and then retired. */
    static final String RETIRED_DOC_STATUS = """
            package fx;
            public enum DocStatus { DRAFT, REVIEW, PUBLISHED, RETIRED }
            """;

    /** The set {@code Library} that holds {@code Docs} alone. */
    static final String DOCS_LIBRARY = """
            package fx;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            @StateGraphs public interface Library extends Machines { Docs docs(); }
            """;

    /** The result of an operation of {@code Docs}, as its facade spells it. */
    static final String OUTCOME = "Outcome<Doc, DocStatus, DocTransition>";

    /** The operation that publishes a document, as the shared facades declare it. */
    static final String PUBLISH_OPERATION = "publish(Doc doc)";

    /** The end of the edge that publishes a document, where the shared facades name its action and nothing more. */
    static final String PUBLISH_ACTION = "action = DocActionsRefs.Publish.class)";

    /** The terminal state of a definition whose documents end published. */
    static final String ENDS_PUBLISHED = "terminals = PUBLISHED";

    /** The terminal state of a definition whose documents end archived. */
    static final String ENDS_ARCHIVED = "terminals = ARCHIVED";

    /** The reason of a state policy that gives none. */
    static final String BLANK_REASON = "otherwise = \" \"";

    /** The line that makes an interface a generated machine. */
    static final String GENERATED_MACHINE = "@GenerateGraphApi\n";

    /** The line of the shared set that holds the machine of the pages. */
    static final String PAGES_ACCESSOR = "    Pages pages();\n";

    /** The option that has javac run no annotation processor. */
    static final String NO_PROCESSING = "-proc:none";

    /** The option that gives javac its class path. */
    static final String CLASS_PATH = "-classpath";

    private SharedParts() { }

    /** The parameters a method of the facade {@code Docs} is declared with, those of an operation or others. */
    @RequiredArgsConstructor
    enum Parameters {
        NONE(""),
        ENTITY("Doc doc"),
        ANOTHER_ENTITY("Object doc"),
        INPUT("Doc doc, String reason"),
        WIDER_INPUT("Doc doc, CharSequence reason"),
        TWO_INPUTS("Doc doc, String first, String second"),
        ARRAY_INPUT("Doc doc, String[] reasons"),
        VARARGS("Doc doc, String... reasons");

        private final String text;

        /** The parameters as a declaration spells them, without their parentheses. */
        @Override
        public String toString() {
            return text;
        }
    }

    /** The class path of the test itself. */
    static String classPath() {
        return System.getProperty("java.class.path");
    }

    /** The options that have javac run {@code processors} alone, in that order. */
    @SafeVarargs
    static List<String> running(Class<? extends Processor>... processors) {
        StringJoiner names = new StringJoiner(",");
        for (Class<? extends Processor> processor : processors) {
            names.add(processor.getName());
        }
        return List.of("-processor", names.toString());
    }

    /** What the static method {@code run()} of {@code type}, a class {@code result} compiled, returns. */
    static Object run(Compilation.Result result, TypeName type) throws ReflectiveOperationException {
        return result.load(type).getMethod("run").invoke(null);
    }

    /** The method of the companion of {@code Docs} that publishes a document with an input of {@code input}. */
    static Method publishing(Compilation.Result result, Class<?> input) throws ReflectiveOperationException {
        return result.load(FxTypes.DOCS_RUNTIME).getMethod("publish", result.load(FxTypes.DOC), input);
    }
}
