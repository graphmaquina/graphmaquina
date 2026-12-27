package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.name.TypeName;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The names that several fixtures give to types of the unnamed package. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Unnamed {

    /** The entity of the machine {@link #TICKETS}. */
    public static final TypeName DOC = new TypeName("Doc");
    public static final TypeName TICKETS = new TypeName("Tickets");
    /** A second machine over {@link #DOC}, and the one it watches. */
    public static final TypeName DOCS = new TypeName("Docs");
    public static final TypeName PAGES = new TypeName("Pages");

    public static final TypeName ORDER = new TypeName("Order");
    public static final TypeName ORDERS = new TypeName("Orders");
    /** The host of the action of {@link #ORDERS}. */
    public static final TypeName PAYMENTS = new TypeName("Payments");

    public static final TypeName BASE = new TypeName("Base");
    public static final TypeName HANDLERS = new TypeName("Handlers");
    public static final TypeName HOST = new TypeName("Host");
    /** A class named like the package {@link Shop#PACKAGE}. */
    public static final TypeName SHOP = new TypeName("shop");
    /** A class named like {@link Shop#X}. */
    public static final TypeName X = new TypeName("X");
}
