package io.github.graphmaquina.codegen.internal;

import io.github.graphmaquina.codegen.model.MachineParameter;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.nio.file.Path;
import java.util.Locale;
import lombok.NonNull;

/**
 * What a message is about, in the words it writes before the name: {@code the machine} in
 * {@code the machine pay.Orders}. There is one type per kind of name, so a subject takes no name of another kind. The
 * words of an enum's constant are the constant's own.
 */
public sealed interface Subject {

    /** The words alone, such as {@code the machine interface}. */
    default String describe() {
        return "the " + ((Enum<?>) this).name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** A type an application declares or the generator creates. */
    enum Type implements Subject {
        MACHINE, MACHINE_INTERFACE, PEER, PEER_MACHINE, HOST, TYPE, GENERATED_TYPE, GENERATED_SYMBOL, VOCABULARY,
        PAIR_VOCABULARY, REASON_ENUM, REFERENCES_CONTAINER;

        public String describe(@NonNull TypeName name) {
            return describe() + " " + name;
        }

        public String describe(@NonNull SimpleName name) {
            return describe() + " " + name;
        }

        /** Opens the refusal of a second claim of {@code name}: what claims it follows. */
        public String describeClaimed(@NonNull TypeName name) {
            return describe(name) + " is claimed by ";
        }

        /** The type {@code name} spells, with {@code owner}, the machine that declares it. */
        public String describeDeclared(@NonNull SpelledName name, @NonNull TypeName owner) {
            return describe() + " " + name + " declared by " + owner;
        }

        /** The type generated in {@code packageName} for {@code originName}, which is of the kind {@code origin}. */
        public GeneratedUnit describeGenerated(@NonNull Type origin, @NonNull TypeName originName,
                @NonNull PackageName packageName) {
            return describeGenerated(origin.describe(originName), packageName);
        }

        /** The type generated in {@code packageName} for the pair of {@code machine} and {@code peer}. */
        public GeneratedUnit describeGenerated(@NonNull TypeName machine, @NonNull SpelledName peer,
                @NonNull PackageName packageName) {
            return describeGenerated(MACHINE.describe(machine) + " over " + peer, packageName);
        }

        private GeneratedUnit describeGenerated(String originDescription, PackageName packageName) {
            return new GeneratedUnit(describe() + " generated for " + originDescription + " in "
                    + packageName.describe());
        }
    }

    /** A member of a type. */
    enum Member implements Subject {
        MEMBER, METHOD, FIELD, PROPERTY, SYMBOL;

        public String describe(@NonNull MemberName name) {
            return describe() + " " + name;
        }

        /** The same for a member that {@code name} spells with its type, or for a generated symbol, which is a type. */
        public String describe(@NonNull SpelledName name) {
            return describe() + " " + name;
        }

        public String describe(@NonNull MemberName name, @NonNull TypeName owner) {
            return describe(name) + " of " + owner;
        }
    }

    /** A file or a directory. */
    enum Place implements Subject {
        GENERATED_SOURCES, WORK_DIRECTORY, CLASS_OUTPUT, ORIGINAL_SOURCE;

        public String describe(@NonNull Path path) {
            return describe() + " " + path;
        }

        public String describe(@NonNull SourcePath path) {
            return describe() + " " + path;
        }
    }

    /**
     * The type a machine passes to {@code Machine} for a parameter of it, such as {@code the state type}.
     *
     * @param parameter the parameter the type is passed for
     */
    record PassedType(@NonNull MachineParameter parameter) implements Subject {

        @Override
        public String describe() {
            return "the " + parameter + " type";
        }

        public String describe(@NonNull RenderedType type) {
            return describe() + " " + type;
        }

        public String describe(@NonNull RenderedType type, @NonNull TypeName machine) {
            return describe(type) + " of " + machine;
        }
    }
}
