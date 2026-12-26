package io.github.graphmaquina.codegen;

import io.github.graphmaquina.annotation.internal.GeneratedCompanion;
import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.codegen.name.TypeName;
import java.lang.annotation.Repeatable;

/**
 * The names of the types that both the generator and the annotation processor look for in what they read or write into
 * the sources they generate, declared once for both.
 */
public final class SharedTypeNames {

    /**
     * {@link AutomaticChain}: the type of the {@code automaticChain} element of a machine's {@code Definition}, which
     * the generator writes, and of the setting the processor's companion declares on the graph's builder.
     */
    public static final TypeName AUTOMATIC_CHAIN = TypeName.of(AutomaticChain.class);

    /** {@link GeneratedCompanion}: what the processor marks a companion with, and the generator recognizes it by. */
    public static final TypeName GENERATED_COMPANION = TypeName.of(GeneratedCompanion.class);

    /** {@link Machine}: what a facade extends, and what a companion's methods take. */
    public static final TypeName MACHINE = TypeName.of(Machine.class);

    /** {@link Repeatable}: what an annotation of a vocabulary names its container with. */
    public static final TypeName REPEATABLE = TypeName.of(Repeatable.class);

    /** {@link SuppressWarnings}: what every generated type that names a type of the application carries. */
    public static final TypeName SUPPRESS_WARNINGS = TypeName.of(SuppressWarnings.class);

    private SharedTypeNames() {
    }
}
