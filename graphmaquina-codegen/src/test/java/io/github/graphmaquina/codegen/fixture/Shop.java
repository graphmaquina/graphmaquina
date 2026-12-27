package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.TypeName;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The names that several fixtures give to types of the package {@code shop}. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Shop {

    public static final PackageName PACKAGE = new PackageName("shop");

    /** The entity of the machine {@link #ORDERS}. */
    public static final TypeName ORDER = new TypeName("shop.Order");
    public static final TypeName ORDERS = new TypeName("shop.Orders");
    public static final TypeName STATUS = new TypeName("shop.Status");
    /** The transition enum that goes with {@link #STATUS}. */
    public static final TypeName MOVE = new TypeName("shop.Move");
    /** The class that nests the enums of {@link #ORDERS} in some fixtures. */
    public static final TypeName STATUSES = new TypeName("shop.Statuses");
    /** The class that nests the hosts of the actions of {@link #ORDERS}. */
    public static final TypeName HOSTS = new TypeName("shop.Hosts");
    public static final TypeName MODEL = new TypeName("shop.Model");
    public static final TypeName OUTER = new TypeName("shop.Outer");
    public static final TypeName MID = new TypeName("shop.Mid");
    public static final TypeName B = new TypeName("shop.B");
    public static final TypeName X = new TypeName("shop.X");
}
