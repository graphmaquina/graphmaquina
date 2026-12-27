package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;

/** The names of the types of the package {@code pay}, which the fixtures of a producer declare. */
final class PayTypes {

    static final TypeName PAYMENT_STATUS = new TypeName("pay.PaymentStatus");
    static final TypeName PAYMENT_TRANSITION = new TypeName("pay.PaymentTransition");
    static final TypeName PAYMENTS = new TypeName("pay.Payments");

    private PayTypes() { }
}
