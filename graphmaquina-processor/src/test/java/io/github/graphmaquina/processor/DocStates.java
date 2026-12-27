package io.github.graphmaquina.processor;

import io.github.graphmaquina.name.StateName;

/** The states of the documents of the fixtures, which the tests write by their names. */
final class DocStates {

    static final StateName DRAFT = new StateName("DRAFT");
    static final StateName REVIEW = new StateName("REVIEW");
    static final StateName PUBLISHED = new StateName("PUBLISHED");
    static final StateName ARCHIVED = new StateName("ARCHIVED");

    private DocStates() { }
}
