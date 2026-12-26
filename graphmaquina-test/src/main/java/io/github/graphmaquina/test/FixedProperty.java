package io.github.graphmaquina.test;

import lombok.RequiredArgsConstructor;

/**
 * The properties that the assertions of this module check under a label that never varies. The few that name a
 * position, a key or a type as well are the records of {@link CheckedProperty}.
 */
@RequiredArgsConstructor
public enum FixedProperty implements CheckedProperty {

    ABORTED_AUTOMATIC_STEP("aborted automatic step"),
    ABORTED_REACTION("aborted reaction"),
    ACTION("action"),
    ACTIONS("actions"),
    APPLIED("applied"),
    APPLIED_SIZE("applied size"),
    ASYNC("async"),
    ASYNC_ACTION("async action"),
    AT("at"),
    AUTOMATIC("automatic"),
    AUTOMATIC_ABORT("automatic abort"),
    AUTOMATIC_BLOCK("automatic block"),
    AUTOMATIC_FAILURE("automatic failure"),
    AUTOMATIC_TRANSITIONS("automatic transitions"),
    AUTOMATIC_CHAIN("automaticChain"),
    CALL("call"),
    CASCADE_PATH("cascade path"),
    CAUSE("cause"),
    CHANGES("changes"),
    CHILD("child"),
    CHILD_STARTS("child starts"),
    CHOSEN("chosen"),
    CODE("code"),
    CODES("codes"),
    COMPLETION("completion"),
    CONTENT("content"),
    COUNT("count"),
    CYCLES("cycles"),
    DEFAULT_REASON("default reason"),
    DEPTH("depth"),
    ENTITY("entity"),
    ENTITY_AUTOMATIC_STEPS("entity automatic steps"),
    ENTITY_REACTIONS("entity reactions"),
    ENTITY_RECORDS("entity records"),
    ENTITY_STATE("entity state"),
    ENTRY("entry"),
    ENTRY_TYPES("entry types"),
    ERROR_COUNT("error count"),
    EXITS("exits"),
    EXPLANATION("explanation"),
    EXTERNAL("external"),
    FAILED_ENTITY("failed entity"),
    FAILS_ON("failsOn"),
    FAILURE("failure"),
    FAILURE_KIND("failure kind"),
    FAILURE_ROUTE_CONTINUES("failure route continues"),
    FAILURE_TRANSITION("failure transition"),
    FROM("from"),
    GATE("gate"),
    GUARD("guard"),
    GUARDS("guards"),
    HOOK("hook"),
    HOPS("hops"),
    INITIAL("initial"),
    INPUT("input"),
    INPUT_IDENTITY("input identity"),
    INPUT_TYPE("input type"),
    INVOCATION("invocation"),
    KEY("key"),
    KEYS("keys"),
    KIND("kind"),
    LAST_ENTRY("last entry"),
    MOVED_TO("moved to"),
    NAMES("names"),
    NODE("node"),
    NODES("nodes"),
    OUTCOME("outcome"),
    PARENT("parent"),
    PARENT_KEY("parent key"),
    PATH("path"),
    PEER("peer"),
    PENDING("pending"),
    PENDING_SIZE("pending size"),
    PHASE("phase"),
    PREVIOUS("previous"),
    PROBLEM_COUNT("problem count"),
    REACHABLE("reachable"),
    REASON("reason"),
    RECORDED_STATE("recorded state"),
    RECOVERY_CONTINUES("recovery continues"),
    RECOVERY_RULE("recovery rule"),
    RECOVERY_RULES("recovery rules"),
    REJECTIONS("rejections"),
    REQUESTED_TRANSITION("requested transition"),
    RULES("rules"),
    SHORTEST_PATH("shortest path"),
    SIZE("size"),
    STATE("state"),
    STATES_WRITTEN("states written"),
    STATUS("status"),
    STATUSES("statuses"),
    SUBMACHINE("submachine"),
    SUCCESSORS("successors"),
    SYNC_ACTION("sync action"),
    TARGET("target"),
    TERMINALS("terminals"),
    TIMEOUT("timeout"),
    TO("to"),
    TRANSITION("transition"),
    TRANSITIONS("transitions"),
    TYPE("type"),
    VARIANT("variant"),
    WATCH("watch");

    private final String label;

    @Override
    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
