package io.github.graphmaquina.codegen.manifest;

import io.github.graphmaquina.codegen.name.MemberName;

/**
 * A member of one of the JSON documents {@link ManifestCodec} reads and writes, which it does with the same constant.
 * There is one enum per JSON object, since a name does not mean one thing: the {@code sources} of a request are
 * directories of the author, those of an inventory generated files. The members are the components of the records the
 * documents hold, so the name of each is the constant's in camel case.
 */
sealed interface JsonMember {

    /** The name the document gives the member. */
    default MemberName memberName() {
        return MemberName.of((Enum<?>) this);
    }

    /** This member as a refusal names it, such as {@code member 'sources'}. */
    default String describe() {
        return "member '" + memberName() + "'";
    }

    /** What opens a document: its schema, in all but the requests, then the tool version, in an index and a manifest. */
    enum Header implements JsonMember { SCHEMA_VERSION, TOOL_VERSION }

    /** The members of the three requests, of which each has some. */
    enum Request implements JsonMember {
        PROJECT_DIRECTORY, SOURCES, CLASSPATH, SOURCES_OUTPUT, PROCESSOR_SOURCES_OUTPUT, CLASSES_OUTPUT, WORK_DIRECTORY,
        COMPILATION_ID, RELEASE, ENCODING, OUTPUT_DIRECTORY
    }

    /** The members of an export index, after its header. */
    enum Index implements JsonMember { COMPILATION_ID, MODEL, ANNOTATION_TYPES }

    /** The members of the model of an export index. */
    enum Model implements JsonMember { GRAPHS, SYMBOLS }

    /** The members of a graph of a model. */
    enum Graph implements JsonMember {
        FACADE, PACKAGE_NAME, ENTITY_TYPE, STATE_TYPE, STATES, TRANSITION_TYPE, TRANSITIONS, PEERS, ORIGIN
    }

    /** The members of a symbol of a model. */
    enum Symbol implements JsonMember { QUALIFIED_NAME, HOST, MEMBER, KINDS, CANDIDATES, PROPERTY, ORIGIN }

    /** The members of a candidate of a symbol. */
    enum Candidate implements JsonMember {
        DECLARING_TYPE, NAME, PARAMETER_TYPES, RETURN_TYPE, ROLE, STATIC_MEMBER, ORIGIN
    }

    /** The members of the property of a symbol. */
    enum Property implements JsonMember { DECLARING_TYPE, LOGICAL_NAME, DECLARATION_NAME, DIRECT_GETTER, ORIGIN }

    /** The members of the place in a source that a graph, a symbol, a candidate or a property comes from. */
    enum Origin implements JsonMember { PATH, LINE, COLUMN }

    /** The members of a compile manifest, after its header. */
    enum Manifest implements JsonMember { LOCAL, DEPENDENCIES, PROCESSOR_INVENTORY, OWNED_SOURCES }

    /** The members of an inventory of owned outputs, after its schema. */
    enum Inventory implements JsonMember { SOURCES, BINARIES, RESOURCES, EXCLUDED_BINARIES }

    /** The one member of the processor's own inventory, after its schema. */
    enum ProcessorInventory implements JsonMember { GENERATED_TYPES }
}
