package io.github.graphmaquina.runtime;

import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;

/** A state that a machine wrote in a doc through its setter. */
record DocWrite(Doc doc, DocStatus status) { }
