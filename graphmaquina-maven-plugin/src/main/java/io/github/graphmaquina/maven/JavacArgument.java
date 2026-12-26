package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * One argument of the command line of javac, exactly as the compiler passes it: an option, the value of the option
 * before it, or both in one. Any text is one, since an option this plugin does not know reaches javac untouched.
 *
 * @param value the argument
 */
record JavacArgument(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
