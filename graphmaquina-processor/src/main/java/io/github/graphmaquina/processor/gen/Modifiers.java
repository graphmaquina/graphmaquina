package io.github.graphmaquina.processor.gen;

import java.util.Locale;

/** The modifiers a companion declares a type or a member with, in each combination it uses, as Java spells them. */
enum Modifiers {
    PUBLIC, PUBLIC_STATIC, PUBLIC_FINAL, PUBLIC_STATIC_FINAL, PRIVATE, PRIVATE_STATIC, PRIVATE_FINAL;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
