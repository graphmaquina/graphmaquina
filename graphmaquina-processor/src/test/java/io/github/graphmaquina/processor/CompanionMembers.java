package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.MemberName;
import java.lang.reflect.Method;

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

    private CompanionMembers() { }

    /** The method of the companion of {@code Docs} that publishes a document with an input of {@code input}. */
    static Method publishing(Compilation.Result result, Class<?> input) throws ReflectiveOperationException {
        return result.load(FxTypes.DOCS_RUNTIME).getMethod("publish", result.load(FxTypes.DOC), input);
    }
}
