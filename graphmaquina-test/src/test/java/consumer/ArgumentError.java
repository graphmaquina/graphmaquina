package consumer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * What the library answers to an argument it refuses, with the message a caller reads written out. The three
 * {@code FOREIGN_} messages end where the name of the enum the argument should have belonged to begins.
 */
@Getter
@RequiredArgsConstructor
enum ArgumentError {

    NULL_CAUSE("cause is marked non-null but is null"),
    NULL_CHILD("child is marked non-null but is null"),
    NULL_CONDITION("condition is marked non-null but is null"),
    NULL_CONTEXT("context is marked non-null but is null"),
    NULL_ENTITY("entity is marked non-null but is null"),
    NULL_EXPECTED("expected is marked non-null but is null"),
    NULL_FROM("from is marked non-null but is null"),
    NULL_GETTER("getter is marked non-null but is null"),
    NULL_KEY("key is marked non-null but is null"),
    NULL_KEYS("keys is marked non-null but is null"),
    NULL_KIND("kind is marked non-null but is null"),
    NULL_NAME("name is marked non-null but is null"),
    NULL_NODE("node is marked non-null but is null"),
    NULL_ORIGIN("origin is marked non-null but is null"),
    NULL_OUTCOME("outcome is marked non-null but is null"),
    NULL_PARENT("parent is marked non-null but is null"),
    NULL_PATH("path is marked non-null but is null"),
    NULL_PHASE("phase is marked non-null but is null"),
    NULL_PROPERTY("property is marked non-null but is null"),
    NULL_REASON("reason is marked non-null but is null"),
    NULL_REQUESTED("requested is marked non-null but is null"),
    NULL_RESOURCE("resource is marked non-null but is null"),
    NULL_STATE("state is marked non-null but is null"),
    NULL_STATUS("status is marked non-null but is null"),
    NULL_TERMINAL("terminal is marked non-null but is null"),
    NULL_TO("to is marked non-null but is null"),
    NULL_TRANSITION("transition is marked non-null but is null"),
    NULL_TRANSITIONS("transitions is marked non-null but is null"),
    NULL_TYPES("types is marked non-null but is null"),
    NULL_VALUE("value is marked non-null but is null"),
    NULL_OPTIONS("options"),
    NEGATIVE_INDEX("index must not be negative: -1"),
    UNKNOWN_NODE("unknown node: OTHER"),
    FOREIGN_STATE("state OTHER is not a state of "),
    FOREIGN_FROM("from OTHER is not a state of "),
    FOREIGN_TRANSITION("transition OTHER is not a transition of ");

    private final String message;
}
