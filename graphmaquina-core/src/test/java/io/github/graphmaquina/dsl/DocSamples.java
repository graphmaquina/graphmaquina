package io.github.graphmaquina.dsl;

import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;

/** The doc of the tests that need any one doc: only its status matters to them. */
public final class DocSamples {

    private DocSamples() { }

    /** A new doc in {@code status}, which is null for a doc whose state was never set. */
    public static Doc doc(DocStatus status) {
        return new Doc("1", status);
    }
}
