package io.github.graphmaquina.processor;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.lang.reflect.Method;
import java.util.regex.Pattern;

/**
 * The methods by which a test reaches a generated companion it loads. The name of each is written out: the tests pin
 * what the processor calls its members.
 */
final class CompanionMembers {

    /** The method of a machine's companion that gives its graph. */
    static final MemberName GRAPH = new MemberName("graph");

    /** The method of a set's companion that gives a builder of the set. */
    static final MemberName BUILDER = new MemberName("builder");

    /** The method of that builder that gives the set. */
    static final MemberName BUILD = new MemberName("build");

    /** The method of the companion of {@code Library} that gives the machine {@code Docs}. */
    static final MemberName DOCS = new MemberName("docs");

    /** The method of a machine's companion that gives what its annotations declare. */
    static final MemberName STRUCTURE = new MemberName("structure");

    /** The operation of the companion of {@code Docs} that submits a document. */
    static final MemberName SUBMIT = new MemberName("submit");

    /** The operation of that companion that publishes a document. */
    static final MemberName PUBLISH = new MemberName("publish");

    /** The method of a machine that decides the watches of an entity again. */
    static final MemberName REEVALUATE = new MemberName("reevaluate");

    /** The method of a set's builder that adds an observer. */
    static final MemberName OBSERVER = new MemberName("observer");

    /** The method of a set's builder that gives one machine a timeout of its own. */
    static final MemberName ASYNC_TIMEOUT = new MemberName("asyncTimeout");

    /** The method of a set's builder that sets its clock. */
    static final MemberName CLOCK = new MemberName("clock");

    private CompanionMembers() { }

    /** The definition that the {@code structure()} of {@code companion} returns. */
    static GraphDefinition<?, ?, ?> structure(Compilation.Result result, TypeName companion)
            throws ReflectiveOperationException {
        return (GraphDefinition<?, ?, ?>) result.load(companion).getMethod(STRUCTURE.value()).invoke(null);
    }

    /** Where {@code structure()} is declared in {@code source}, that of a companion, or a negative number. */
    static int structureIndex(String source) {
        return source.indexOf(" " + STRUCTURE + "() {");
    }

    /** The method of the companion of {@code Docs} that publishes a document with an input of {@code input}. */
    static Method publishing(Compilation.Result result, Class<?> input) throws ReflectiveOperationException {
        return result.load(FxTypes.DOCS_RUNTIME).getMethod(PUBLISH.value(), result.load(FxTypes.DOC), input);
    }

    /** How many times {@code partText} is written in {@code source}, that of a generated type. */
    static int occurrences(String source, String partText) {
        return source.split(Pattern.quote(partText), -1).length - 1;
    }
}
