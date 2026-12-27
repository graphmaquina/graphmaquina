package io.github.graphmaquina.internal;

/**
 * The class tokens the library takes and refuses when they are primitive, each under the name a message gives it. Not
 * part of the API.
 */
public enum TypeArgument {
    /** The entity type of a machine key. */
    ENTITY,
    /** The type a reader of a flow asks its entity as. */
    ENTITY_TYPE,
    /** The type a guard or an action asks the operation input as. */
    INPUT_TYPE,
    /** The type of the values of a flow key. */
    FLOW_KEY_TYPE;

    /** Refuses a primitive class token given as this. */
    public String describePrimitive() {
        return Texts.describeWords(this) + " must be a reference type; use its wrapper class";
    }
}
