package io.github.graphmaquina.internal;

import lombok.RequiredArgsConstructor;

/**
 * What a graph declares for one of its states, in the words that name it in a message before the state. Not part of the
 * API.
 */
@RequiredArgsConstructor
public enum StateMember {
    /** The watch declared on the state. */
    WATCH("the watch of "),
    /** The sub-machine bound to the state. */
    SUBMACHINE("the sub-machine of "),
    /** The order in which the automatic edges of the state are tried. */
    AUTOMATIC_ORDER("the automaticOrder of "),
    /** How the binding of the state reaches the child from the parent. */
    CHILD_OF("the childOf of "),
    /** How the binding of the state reaches the parent from the child. */
    PARENT_OF("the parentOf of "),
    /** How the watch of the state reaches the owner from a peer. */
    OWNER_OF("the ownerOf of "),
    /** How the watch of the state reaches the peers from the owner. */
    PEERS_OF("the peersOf of ");

    /** The words, with the space that separates them from the state. */
    final String label;
}
