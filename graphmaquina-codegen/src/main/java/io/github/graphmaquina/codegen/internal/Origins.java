package io.github.graphmaquina.codegen.internal;

import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import lombok.NonNull;

/** Where a declaration stands, as a message says it inside its text. */
public final class Origins {

    private Origins() {
    }

    /** The file and the line of {@code origin}, such as {@code pay/Orders.java:12}. */
    public static String describe(@NonNull SourceLocation origin) {
        return origin.path().value() + ':' + origin.line();
    }

    /** The member {@code symbol} names, with its host and where it is declared. */
    public static String describe(@NonNull SymbolDescriptor symbol) {
        return symbol.host() + "#" + symbol.member() + " at " + describe(symbol.origin());
    }
}
