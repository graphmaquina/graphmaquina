package consumer;

/**
 * The property a failed assertion names, as the tests expect it. The words are what a user reads, so they are written
 * out here and never taken from the library; a label with a type in it is created where a test needs it.
 */
record Property(String text) {

    static final Property ABORTED_AUTOMATIC_STEP = new Property("aborted automatic step");
    static final Property ABORTED_REACTION = new Property("aborted reaction");
    static final Property ACTION = new Property("action");
    static final Property ACTIONS = new Property("actions");
    static final Property APPLIED = new Property("applied");
    static final Property APPLIED_SIZE = new Property("applied size");
    static final Property ASYNC = new Property("async");
    static final Property ASYNC_ACTION = new Property("async action");
    static final Property AT = new Property("at");
    static final Property AUTOMATIC = new Property("automatic");
    static final Property AUTOMATIC_ABORT = new Property("automatic abort");
    static final Property AUTOMATIC_BLOCK = new Property("automatic block");
    static final Property AUTOMATIC_FAILURE = new Property("automatic failure");
    static final Property AUTOMATIC_TRANSITIONS = new Property("automatic transitions");
    static final Property AUTOMATIC_CHAIN = new Property("automaticChain");
    static final Property CALL = new Property("call");
    static final Property CASCADE_PATH = new Property("cascade path");
    static final Property CAUSE = new Property("cause");
    static final Property CHANGES = new Property("changes");
    static final Property CHILD = new Property("child");
    static final Property CHILD_STARTS = new Property("child starts");
    static final Property CHOSEN = new Property("chosen");
    static final Property CODE = new Property("code");
    static final Property CODES = new Property("codes");
    static final Property COMPLETION = new Property("completion");
    static final Property CONTENT = new Property("content");
    static final Property COUNT = new Property("count");
    static final Property CYCLES = new Property("cycles");
    static final Property DEFAULT_REASON = new Property("default reason");
    static final Property DEPTH = new Property("depth");
    static final Property DETAIL = new Property("detail");
    static final Property ENTITY = new Property("entity");
    static final Property ENTITY_AUTOMATIC_STEPS = new Property("entity automatic steps");
    static final Property ENTITY_REACTIONS = new Property("entity reactions");
    static final Property ENTITY_RECORDS = new Property("entity records");
    static final Property ENTITY_STATE = new Property("entity state");
    static final Property ENTRY = new Property("entry");
    static final Property ENTRY_TYPES = new Property("entry types");
    static final Property ERROR_COUNT = new Property("error count");
    static final Property EXITS = new Property("exits");
    static final Property EXPLANATION = new Property("explanation");
    static final Property EXTERNAL = new Property("external");
    static final Property FAILED_ENTITY = new Property("failed entity");
    static final Property FAILS_ON = new Property("failsOn");
    static final Property FAILURE = new Property("failure");
    static final Property FAILURE_KIND = new Property("failure kind");
    static final Property FAILURE_ROUTE_CONTINUES = new Property("failure route continues");
    static final Property FAILURE_TRANSITION = new Property("failure transition");
    static final Property FROM = new Property("from");
    static final Property GATE = new Property("gate");
    static final Property GUARD = new Property("guard");
    static final Property GUARDS = new Property("guards");
    static final Property HOOK = new Property("hook");
    static final Property HOPS = new Property("hops");
    static final Property IDENTITY = new Property("identity");
    static final Property INITIAL = new Property("initial");
    static final Property INPUT = new Property("input");
    static final Property INPUT_IDENTITY = new Property("input identity");
    static final Property INPUT_TYPE = new Property("input type");
    static final Property INVOCATION = new Property("invocation");
    static final Property KEY = new Property("key");
    static final Property KEYS = new Property("keys");
    static final Property KIND = new Property("kind");
    static final Property LAST_ENTRY = new Property("last entry");
    static final Property MOVED_TO = new Property("moved to");
    static final Property NAMES = new Property("names");
    static final Property NODE = new Property("node");
    static final Property NODES = new Property("nodes");
    static final Property OUTCOME = new Property("outcome");
    static final Property PARENT = new Property("parent");
    static final Property PARENT_KEY = new Property("parent key");
    static final Property PATH = new Property("path");
    static final Property PEER = new Property("peer");
    static final Property PENDING = new Property("pending");
    static final Property PENDING_SIZE = new Property("pending size");
    static final Property PHASE = new Property("phase");
    static final Property PREVIOUS = new Property("previous");
    static final Property PROBLEM_COUNT = new Property("problem count");
    static final Property REACHABLE = new Property("reachable");
    static final Property REASON = new Property("reason");
    static final Property RECORDED_STATE = new Property("recorded state");
    static final Property RECOVERY_CONTINUES = new Property("recovery continues");
    static final Property RECOVERY_RULE = new Property("recovery rule");
    static final Property RECOVERY_RULES = new Property("recovery rules");
    static final Property REJECTIONS = new Property("rejections");
    static final Property REQUESTED_TRANSITION = new Property("requested transition");
    static final Property RULES = new Property("rules");
    static final Property SHORTEST_PATH = new Property("shortest path");
    static final Property SIZE = new Property("size");
    static final Property STATE = new Property("state");
    static final Property STATES = new Property("states");
    static final Property STATES_WRITTEN = new Property("states written");
    static final Property STATUS = new Property("status");
    static final Property STATUSES = new Property("statuses");
    static final Property SUBMACHINE = new Property("submachine");
    static final Property SUCCESSORS = new Property("successors");
    static final Property SYNC_ACTION = new Property("sync action");
    static final Property TARGET = new Property("target");
    static final Property TERMINALS = new Property("terminals");
    static final Property TIMEOUT = new Property("timeout");
    static final Property TO = new Property("to");
    static final Property TRANSITION = new Property("transition");
    static final Property TRANSITIONS = new Property("transitions");
    static final Property TYPE = new Property("type");
    static final Property VARIANT = new Property("variant");
    static final Property WATCH = new Property("watch");

    /** Whether a list has an entry at {@code index}. */
    static Property indexPresent(int index) {
        return new Property("index " + index + " present");
    }

    /** The state at {@code index} of a path that was asked for. */
    static Property pathStep(int index) {
        return new Property("path[" + index + "]");
    }

    /** The exit of a submachine through {@code terminal}. */
    static Property exit(Enum<?> terminal) {
        return new Property("exit " + terminal.name());
    }

    /** What a probe was told to answer to its call number {@code call}, counted from 1. */
    static Property scriptedResponse(int call) {
        return new Property("scripted response for call " + call);
    }

    @Override
    public String toString() { return text; }
}
