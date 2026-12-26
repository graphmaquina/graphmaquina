/**
 * The names the generator reads, derives and writes, each of a type of its own, so that a name as a source spells it
 * cannot stand where a resolved one is due, nor a package where a type is. The annotation processor uses them too.
 * Every one holds its text in {@code value()} and prints it alone in {@code toString()}; the ones something sorts
 * follow the order of their texts, which is the order of the published index. None checks its text: a name that is
 * wrong reaches the diagnostic that reports it.
 */
package io.github.graphmaquina.codegen.name;
