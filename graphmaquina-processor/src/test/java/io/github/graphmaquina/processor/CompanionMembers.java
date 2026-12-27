package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.MemberName;

/**
 * The names of the methods by which a test reaches a generated companion it loads. Each name is written out: the tests
 * pin what the processor calls its members.
 */
final class CompanionMembers {

    /** The method of a machine's companion that gives its graph. */
    static final MemberName GRAPH = new MemberName("graph");

    /** The method of a set's companion that gives a builder of the set. */
    static final MemberName BUILDER = new MemberName("builder");

    /** The method of that builder that gives the set. */
    static final MemberName BUILD = new MemberName("build");

    private CompanionMembers() { }
}
