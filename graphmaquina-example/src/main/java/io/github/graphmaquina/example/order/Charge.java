package io.github.graphmaquina.example.order;

import lombok.NonNull;

/**
 * Result of a charge attempt against a gateway: either accepted, or declined with the text of the gateway's code, which
 * the reason of the failure shows and nothing else reads.
 */
public record Charge(boolean declined, @NonNull String codeText) {

    public static Charge accepted() { return new Charge(false, "accepted"); }

    public static Charge declined(String codeText) { return new Charge(true, codeText); }
}
