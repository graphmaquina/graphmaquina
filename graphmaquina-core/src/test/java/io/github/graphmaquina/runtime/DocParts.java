package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.Keys.DOCS;

import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;

/**
 * What the tests of this package share when they write a graph of docs: the names of its callbacks, one typed constant
 * each, so that a guard's name given for an action's does not compile, and its states with their policies.
 */
final class DocParts {

    static final ActionName SUBMIT_ACTION = new ActionName("Submit");
    static final ActionName REVIEW_ACTION = new ActionName("Review");
    static final ActionName COLLECT_ACTION = new ActionName("Collect");
    static final ActionName PUBLISH_ACTION = new ActionName("Publish");
    static final ActionName ARCHIVE_ACTION = new ActionName("Archive");
    static final ActionName DISCARD_ACTION = new ActionName("Discard");
    static final ActionName CASCADES_ACTION = new ActionName("cascades");
    static final ActionName KEEPS_ACTION = new ActionName("keeps");
    static final ActionName ASKS_ACTION = new ActionName("asks");
    static final ActionName FETCH_ACTION = new ActionName("Fetch");
    static final ActionName CLEANUP_ACTION = new ActionName("Cleanup");

    static final GuardName READY_GUARD = new GuardName("Ready");
    static final GuardName CAN_SUBMIT_GUARD = new GuardName("CanSubmit");
    static final GuardName READS_GUARD = new GuardName("Reads");
    static final GuardName REMOTE_GUARD = new GuardName("remote");
    static final GuardName ASKS_GUARD = new GuardName("asks");
    static final GuardName WAITS_GUARD = new GuardName("waits");

    /** The guards of an edge that has several, by the order they are declared in. */
    static final GuardName A_GUARD = new GuardName("a");
    static final GuardName B_GUARD = new GuardName("b");
    static final GuardName C_GUARD = new GuardName("c");
    static final GuardName D_GUARD = new GuardName("d");

    static final HookName PERSIST_HOOK = new HookName("Persist");
    static final HookName NOTIFY_HOOK = new HookName("Notify");
    static final HookName AUDIT_HOOK = new HookName("Audit");
    static final HookName FIRST_HOOK = new HookName("First");
    static final HookName SECOND_HOOK = new HookName("Second");

    static final ConditionName ALWAYS = new ConditionName("always");
    static final ConditionName RULE = new ConditionName("rule");
    static final ConditionName BROKEN = new ConditionName("broken");

    /** The policies of {@link #docStates()}, which are also those of the graphs of the doc fixture. */
    static final String DRAFT_POLICY = "a draft is submitted or discarded";
    static final String REVIEW_POLICY = "a review is published";
    static final String PUBLISHED_POLICY = "a publication is archived";

    private DocParts() { }

    /** The states of the doc machine, from DRAFT to ARCHIVED, each with its policy, and no edge yet. */
    static GraphBuilder<Doc, DocStatus, DocTransition> docStates() {
        return StateGraph.define(DOCS).initial(DocStatus.DRAFT).terminal(DocStatus.ARCHIVED)
                .statePolicy(DocStatus.DRAFT, DRAFT_POLICY)
                .statePolicy(DocStatus.REVIEW, REVIEW_POLICY)
                .statePolicy(DocStatus.PUBLISHED, PUBLISHED_POLICY);
    }
}
