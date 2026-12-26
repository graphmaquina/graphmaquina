package io.github.graphmaquina.gradle;

import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.api.tasks.compile.ForkOptions;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.jvm.toolchain.JavaCompiler;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The release and the encoding javac takes for one compilation, derived from its options and from a list of its
 * compiler arguments the way Gradle 9.2.1 hands both to javac.
 *
 * <p>Gradle gives javac its own options ahead of the compiler arguments: {@code options.release} as a
 * {@code --release} and {@code options.encoding} as an {@code -encoding}. javac takes the last {@code --release} and
 * the last {@code -encoding} it is given. The generation derives both from {@code options.compilerArgs} alone, since
 * the argument providers of the compilation may need files that other tasks only write before the compilation runs;
 * the preparation, which runs just before javac, derives them from all the compiler arguments as well and refuses a
 * compilation whose providers change either.</p>
 */
final class CompilerSettings {

    /** A {@code --release} value as a plain decimal number, short enough to be an {@code int}. */
    private static final Pattern RELEASE_NUMBER = Pattern.compile("[1-9][0-9]{0,8}");

    private CompilerSettings() {
    }

    /**
     * The release the generation of {@code compilation} is given: the one javac would compile at if
     * {@code options.compilerArgs} held all its compiler arguments; empty when it is not known.
     */
    static Optional<Integer> generationRelease(JavaCompile compilation) {
        return release(compilation, declaredArguments(compilation.getOptions()));
    }

    /** Whether {@code options.compilerArgs} is what gives {@link #generationRelease} its release. */
    static boolean compilerArgsGiveRelease(CompileOptions options) {
        return releaseArgument(declaredArguments(options)).isPresent();
    }

    /**
     * The encoding the generation of {@code compilation} is given: the one javac would read the sources in if
     * {@code options.compilerArgs} held all its compiler arguments; empty when the compilation names none.
     */
    static Optional<EncodingName> generationEncoding(JavaCompile compilation) {
        return encoding(compilation, declaredArguments(compilation.getOptions()));
    }

    /**
     * The compiler arguments {@code options.compilerArgs} holds, each turned into a string the way Gradle turns it
     * before javac sees it: {@code toString()}, a {@code null} kept as it is. The arguments of the argument providers
     * are left out, so none of them runs.
     */
    private static List<String> declaredArguments(CompileOptions options) {
        List<String> arguments = new ArrayList<>();
        for (Object argument : options.getCompilerArgs()) {
            arguments.add(argument == null ? null : argument.toString());
        }
        return arguments;
    }

    /**
     * The release javac compiles {@code compilation} at when it is given {@code arguments} as its compiler arguments:
     * the value of the last {@code --release} among them, spelled {@code --release N} or {@code --release=N}, else
     * {@code options.release}. A value that is not a plain decimal number, which javac refuses, is passed over.
     * Without either, Gradle passes javac {@code -source} and {@code -target} from the source and target
     * compatibility, which default to the language version of the compilation's toolchain, and no {@code --release},
     * so javac compiles against the whole API of the toolchain's JDK: the release is then that language version. It is
     * empty when the compilation has no compiler to ask.
     */
    static Optional<Integer> release(JavaCompile compilation, List<String> arguments) {
        return releaseArgument(arguments).or(() -> Optional.ofNullable(compilation.getOptions().getRelease()
                .orElse(compilation.getJavaCompiler().map((JavaCompiler compiler) ->
                        compiler.getMetadata().getLanguageVersion().asInt()))
                .getOrNull()));
    }

    /**
     * The release the last {@code --release} of {@code arguments} names, spelled {@code --release N} or
     * {@code --release=N}; empty when there is none, or when its value is not a plain decimal number.
     */
    private static Optional<Integer> releaseArgument(List<String> arguments) {
        return JavacOption.RELEASE.lastValueText(arguments)
                .filter((String spelling) -> RELEASE_NUMBER.matcher(spelling).matches())
                .map(Integer::valueOf);
    }

    /**
     * Whether the last {@code --release} of {@code arguments} carries a value that is not a plain decimal number, which
     * javac refuses, so the compilation fails in javac whatever release the rest of its settings give.
     */
    static boolean refusesLastRelease(List<String> arguments) {
        Optional<String> argument = JavacOption.RELEASE.lastValueText(arguments);
        return argument.isPresent() && !RELEASE_NUMBER.matcher(argument.get()).matches();
    }

    /**
     * The encoding javac reads the sources of {@code compilation} in when it is given {@code arguments} as its compiler
     * arguments; empty when the compilation names none.
     *
     * <p>When Gradle starts javac from the command line, as it does when {@code options.fork} is set with
     * {@code forkOptions.javaHome} or {@code forkOptions.executable}, javac takes the last {@code -encoding}: the
     * encoding is the value of the last {@code -encoding} of {@code arguments}, else {@code options.encoding}. Gradle's
     * own Java compiler, in process or in a forked compiler daemon, reads the sources through a file manager it opens
     * in {@code options.encoding}, which then wins over every {@code -encoding}: the encoding is
     * {@code options.encoding}, else the value of the last {@code -encoding} of {@code arguments}.</p>
     */
    static Optional<EncodingName> encoding(JavaCompile compilation, List<String> arguments) {
        CompileOptions options = compilation.getOptions();
        Optional<EncodingName> declared = declaredEncoding(options);
        if (declared.isPresent() && !commandLine(options)) {
            return declared;
        }
        return lastEncoding(arguments).or(() -> declared);
    }

    /** The encoding {@code options.encoding} names. */
    static Optional<EncodingName> declaredEncoding(CompileOptions options) {
        return Optional.ofNullable(options.getEncoding()).map(EncodingName::new);
    }

    /** The encoding the last {@code -encoding} of {@code arguments} names. */
    static Optional<EncodingName> lastEncoding(List<String> arguments) {
        return JavacOption.ENCODING.lastValueText(arguments).map(EncodingName::new);
    }

    /**
     * Whether Gradle 9.2.1 starts javac from the command line for {@code options}, rather than running its own Java
     * compiler in process or in a forked compiler daemon: when {@code options.fork} is set with
     * {@code forkOptions.javaHome} or {@code forkOptions.executable}.
     */
    static boolean commandLine(CompileOptions options) {
        ForkOptions fork = options.getForkOptions();
        return options.isFork() && (fork.getJavaHome() != null || fork.getExecutable() != null);
    }

    /**
     * Whether the generator, reading a request that carries {@code generation}, and javac, reading
     * {@code compilation}, read in the same charset. A request without an encoding is read in UTF-8, and a
     * compilation without one is the same only as a request without one; two names of one charset, such as an alias,
     * are the same; a name this JVM supports no charset for is the same only as itself.
     */
    static boolean sameEncoding(Optional<EncodingName> generation, Optional<EncodingName> compilation) {
        if (compilation.isEmpty()) {
            return generation.isEmpty();
        }
        EncodingName read = generation.orElse(EncodingName.GENERATOR_DEFAULT);
        return read.equals(compilation.get()) || read.sameCharset(compilation.get());
    }
}
