package io.github.graphmaquina.maven;

import lombok.AccessLevel;
import lombok.Getter;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.lifecycle.DefaultLifecycles;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.apache.maven.toolchain.Toolchain;
import org.apache.maven.toolchain.ToolchainManager;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What {@code maven-compiler-plugin} is configured to do for one compilation, and everything a StateGraph goal
 * must agree with before it writes or retires anything.
 *
 * <p>The generator and javac are two processes that must read and write the same files under the same language
 * version. Nothing in Maven enforces that: the compiler is configured in the POM and the generator is started
 * by this plugin, so a project can quietly point one of them somewhere else. Rather than mutate the execution
 * plan Maven already built, every goal reads the effective configuration of the compiler execution it belongs
 * to, and the {@code generate} and {@code generate-test} goals refuse to run when the two disagree, naming both
 * sides and the configuration that would fix it.</p>
 *
 * <p>That execution is the one of the compiler's goal, {@code compile} or {@code testCompile}, that the default
 * lifecycle of the project runs and that compiles the vocabulary the generator writes, whatever its id. An execution
 * runs there when it is bound to a phase of the default lifecycle, the one the StateGraph goals run in: the phase it
 * declares or else the default phase of its goal. One bound to {@code none}, as kotlin-maven-plugin asks of
 * {@code default-compile} and {@code default-testCompile} in a build that compiles its Java sources through
 * executions of its own, never runs and is never read, and neither is one bound to a phase of another lifecycle,
 * such as {@code pre-site}, which runs only when the build invokes that lifecycle, never between the preparation and
 * the completion of a compilation. An execution compiles the vocabulary unless it declares
 * {@code <compileSourceRoots>} of its own that leave out the directory the generator writes into, as an execution
 * that compiles another source root into a multi-release jar does; such an execution runs untouched. A compilation
 * no execution runs is skipped, one that two running executions compile the vocabulary of is refused, and so is one
 * whose execution runs before the preparation or after the completion of the compilation.</p>
 *
 * <p>{@link CompilerSettings} reads the settings of that execution the way Maven itself resolves a parameter, from the
 * effective configuration of the execution and from the user properties, each evaluated as Maven evaluates it for the
 * compiler.</p>
 *
 * <p>{@link CompilerExecutionOrder} checks where the executions of the compiler run in the build, and
 * {@link ProcessorPathRequirements} and {@link CompiledSources} check the annotation processor javac runs and the
 * sources it compiles.</p>
 */
final class CompilerConfiguration {

    /** What to do about a compiler argument that a refusal names, which nothing has to take the place of. */
    private static final String ARGUMENT_REMOVAL_ADVICE =
        "Remove that argument from the configuration of that execution.";

    /** The compilation this configuration is read for, which names the goal and the parameters it reads. */
    @Getter(AccessLevel.PACKAGE)
    private final CompilerExecution execution;

    /**
     * The id of the execution of the compiler this configuration is read from.
     *
     * @return the execution id, as the project model names it
     */
    @Getter(AccessLevel.PACKAGE)
    private final ExecutionId id;

    /**
     * The ids of the running executions of the compiler goal that compile the vocabulary the generator writes, this
     * one among them unless none does.
     */
    private final List<ExecutionId> compiling;

    /**
     * The parameters of the execution, as Maven resolves them.
     *
     * @return the settings this configuration checks
     */
    @Getter(AccessLevel.PACKAGE)
    private final CompilerSettings settings;

    private final Path basedir;

    private CompilerConfiguration(CompilerExecution execution, ExecutionId id, List<ExecutionId> compiling,
            CompilerSettings settings, Path basedir) {
        this.execution = execution;
        this.id = id;
        this.compiling = List.copyOf(compiling);
        this.settings = settings;
        this.basedir = basedir;
    }

    /**
     * Reads the effective configuration of the execution of the compiler that runs {@code execution} for
     * {@code project}: of the running executions of its goal, the one that compiles {@code generatedSources}, else the
     * first of them; when several compile it, the first of those, which {@link #requireOneCompilingExecution} then
     * refuses.
     *
     * @param project the project being built
     * @param session the session, which carries the properties the command line and the JVM set
     * @param execution the compilation the calling goal belongs to
     * @param lifecycles the lifecycles of this build, among them the default lifecycle, a phase of which an execution
     *     must be bound to to run between the preparation and the completion
     * @param generatedSources the directory the generator writes the vocabulary of this compilation into
     * @return the configuration, empty when the default lifecycle runs no execution of the goal, as
     *     {@link #idleReason} reports
     */
    static Optional<CompilerConfiguration> of(MavenProject project, MavenSession session, CompilerExecution execution,
            DefaultLifecycles lifecycles, Path generatedSources) {
        // The order is the one Maven evaluates the expression of a compiler parameter in: the properties of the
        // session — the command line, then the JVM the build runs in — before the properties of the project.
        List<Properties> properties = List.of(session.getUserProperties(), session.getSystemProperties(),
            project.getProperties());
        Path basedir = project.getBasedir().toPath();
        // Maven has already merged the configuration the plugin declares for all of its executions into the
        // configuration of each execution, and an element the execution declares itself — a whole list included —
        // wins over the plugin's, so the configuration of the execution is all there is to read.
        List<CompilerConfiguration> running = new ArrayList<>();
        for (PluginExecution candidate : CompilerExecutionOrder.running(project, execution, lifecycles)) {
            running.add(new CompilerConfiguration(execution, new ExecutionId(candidate.getId()), List.of(),
                new CompilerSettings(execution, configuration(candidate.getConfiguration()), properties, session),
                basedir));
        }
        if (running.isEmpty()) {
            return Optional.empty();
        }
        List<CompilerConfiguration> compilingOnes = running.stream()
            .filter((CompilerConfiguration candidate) -> CompiledSources.compilesDirectory(candidate, generatedSources))
            .toList();
        CompilerConfiguration chosen = compilingOnes.isEmpty() ? running.get(0) : compilingOnes.get(0);
        List<ExecutionId> ids = compilingOnes.stream().map((CompilerConfiguration candidate) -> candidate.id).toList();
        return Optional.of(new CompilerConfiguration(execution, chosen.id, ids, chosen.settings, basedir));
    }

    /**
     * Why the default lifecycle of {@code project} runs no execution of the compiler goal of {@code execution}, as
     * {@link CompilerExecutionOrder#idleReason} tells it.
     */
    static Optional<String> idleReason(MavenProject project, CompilerExecution execution,
            DefaultLifecycles lifecycles) {
        return CompilerExecutionOrder.idleReason(project, execution, lifecycles);
    }

    /**
     * Refuses a compilation whose javac would not run between the preparation and the completion of this compilation,
     * as {@link CompilerExecutionOrder#requireCompilerBetweenPreparationAndCompletion} refuses it.
     */
    void requireCompilerBetweenPreparationAndCompletion(MavenProject project, DefaultLifecycles lifecycles)
            throws MojoExecutionException {
        CompilerExecutionOrder.requireCompilerBetweenPreparationAndCompletion(execution, id, project, lifecycles);
    }

    /**
     * Refuses a compilation whose vocabulary two running executions of the compiler goal compile, naming them. The
     * generator describes one compilation in one request, read from one execution, and a second javac over the same
     * sources and the same class output fails on the classes the first one wrote, after the preparation retired the
     * outputs of the previous compilation.
     *
     * @param request the request the calling goal generates for
     * @throws MojoExecutionException naming the executions and how to keep one of them
     */
    void requireOneCompilingExecution(StateGraphMojo.Request request) throws MojoExecutionException {
        if (compiling.size() < 2) {
            return;
        }
        throw new MojoExecutionException("maven-compiler-plugin runs the executions "
            + compiling.stream().map(ExecutionId::toString).collect(Collectors.joining(" and ")) + " of its "
            + execution.goal() + " goal for this project, and each of them compiles " + request.sourcesOutput()
            + ", the vocabulary the StateGraph generator writes for this"
            + " compilation, which StateGraph supports for one javac only: "
            + CompilerExecutionOrder.describeLoss("the later one would fail on the classes the earlier one wrote")
            + " Keep one of"
            + " them, bind the others to the phase none, or give them <compileSourceRoots> of their own that leave out"
            + " that directory.");
    }

    /** Names, in a message, the execution of the compiler this configuration is read from. */
    String describeExecution() {
        return id.describeIn(Coordinates.COMPILER_PLUGIN);
    }

    /** The configuration of a plugin or of one of its executions, which the model carries as an XML tree. */
    private static Optional<Xpp3Dom> configuration(Object configuration) {
        return configuration instanceof Xpp3Dom dom ? Optional.of(dom) : Optional.empty();
    }

    /**
     * Refuses a compilation that would run under a different JDK than the generator, or under a release the
     * generated vocabulary does not compile with.
     *
     * @param generatorJava the {@code java} executable this plugin starts the generator with
     * @param toolchains the component that resolves the {@code jdk} toolchains of this build
     * @param session the session the toolchains are resolved against
     * @return the javac this compilation runs, which is on the JDK of the generator
     * @throws MojoExecutionException naming both sides when the compiler and the generator disagree
     */
    Javac requireAgreementWith(Executable generatorJava, ToolchainManager toolchains, MavenSession session)
            throws MojoExecutionException {
        requireSupportedRelease();
        Javac javac = javac(toolchains, session);
        if (!Jdk.same(javac.home(), Jdk.home(generatorJava, basedir))) {
            throw new MojoExecutionException(describeExecution() + " " + javac.description() + ", while the StateGraph"
                + " generator runs under " + generatorJava + ". The two"
                + " must be the same JDK, or the vocabulary the generator emits is not the vocabulary javac compiles."
                + " Configure <javaExecutable> of this plugin to the java of the JDK javac compiles with, or have"
                + " javac compile with the JDK of the generator.");
        }
        return javac;
    }

    /**
     * Refuses a compilation that would not run at Java 21 or later.
     *
     * <p>The settings are the ones this compilation reads, as maven-compiler-plugin 3.15.0 reads them: the test
     * compilation takes {@code <testRelease>}, {@code <testSource>} and {@code <testTarget>}, or their
     * {@code maven.compiler.test*} properties, over {@code <release>}, {@code <source>} and {@code <target>} when
     * they are set. A release wins over a source and a target, so they are checked only when no release is set.
     * Advice to configure {@code <release>} is given only where it fixes the compilation: a test release that is
     * set wins over it, so the refusal of one asks for {@code <testRelease>} instead.</p>
     *
     * <p>javac takes the last {@code --release} it is given, and maven-compiler-plugin passes a release that is set
     * as one ahead of the compiler arguments, so the last {@code --release} compiler argument wins over that release,
     * and is what is checked then; its refusal asks for that argument to change. Without a release, the compiler
     * passes {@code -source} and {@code -target}, which javac refuses beside a {@code --release}, so no such argument
     * is read.</p>
     *
     * <p>Without a release, a source or a target left unset is refused as well: {@code source} and {@code target}
     * of {@code maven-compiler-plugin} default to {@code 1.8}, so a compilation that sets neither a release nor
     * both of them compiles the generated vocabulary below Java 21.</p>
     */
    private void requireSupportedRelease() throws MojoExecutionException {
        Optional<Setting> testRelease = settings.testSetting(CompilerParameter.TEST_RELEASE);
        Optional<Setting> release = settings.setting(CompilerParameter.RELEASE);
        Optional<Setting> argument = settings.arguments().last(JavacOption.RELEASE);
        if ((testRelease.isPresent() || release.isPresent()) && argument.isPresent()) {
            requireSupported(argument.get(), "Give that argument a release of " + Jdk.MINIMUM_RELEASE
                + " or later, or remove it.");
            return;
        }
        if (testRelease.isPresent()) {
            requireSupported(testRelease.get(), configure(CompilerParameter.TEST_RELEASE));
            return;
        }
        if (release.isPresent()) {
            requireSupported(release.get(), configure(CompilerParameter.RELEASE));
            return;
        }
        Optional<Setting> source = settings.testSetting(CompilerParameter.TEST_SOURCE)
            .or(() -> settings.setting(CompilerParameter.SOURCE));
        Optional<Setting> target = settings.testSetting(CompilerParameter.TEST_TARGET)
            .or(() -> settings.setting(CompilerParameter.TARGET));
        String below = " of that plugin, which is below Java " + Jdk.MINIMUM_RELEASE;
        if (source.isEmpty() && target.isEmpty()) {
            throw new MojoExecutionException(describeExecution()
                + " configures no release, so it compiles at the default source and target" + below + "; "
                + needed(configure(CompilerParameter.RELEASE)));
        }
        if (source.isPresent()) {
            requireSupported(source.get(), configure(CompilerParameter.RELEASE));
        }
        if (target.isPresent()) {
            requireSupported(target.get(), configure(CompilerParameter.RELEASE));
        }
        if (source.isEmpty() || target.isEmpty()) {
            throw new MojoExecutionException(describeExecution() + " configures "
                + (source.isEmpty() ? target.get() : source.get())
                + " and leaves the other of source and target at the default" + below + ". "
                + CompilerParameter.RELEASE.describeAdvice(Jdk.MINIMUM_RELEASE) + " instead.");
        }
    }

    /**
     * Refuses one release-shaped setting below what the generated vocabulary compiles with.
     *
     * @param setting the setting this compilation compiles with
     * @param remedy the sentence that says what makes this compilation compile at Java 21
     */
    private void requireSupported(Setting setting, String remedy) throws MojoExecutionException {
        int feature = featureVersion(setting.value());
        if (feature > 0 && feature < Jdk.MINIMUM_RELEASE) {
            throw new MojoExecutionException(describeExecution() + " compiles with " + setting + ", but "
                + needed(remedy));
        }
    }

    /** Says what release the generated vocabulary needs, and then {@code remedy}. */
    private static String needed(String remedy) {
        return "the vocabulary the StateGraph generator emits needs Java " + Jdk.MINIMUM_RELEASE + " or later. "
            + remedy;
    }

    /** The advice to configure {@code parameter} at Java 21 for this execution. */
    private static String configure(CompilerParameter parameter) {
        return parameter.describeAdvice(Jdk.MINIMUM_RELEASE) + ".";
    }

    /**
     * The release javac compiles this compilation at, which the generator parses the original sources at and
     * resolves the JDK types they name against, read as maven-compiler-plugin 3.15.0 reads it: {@code <release>}
     * or {@code maven.compiler.release}, else {@code <target>} or {@code maven.compiler.target}, as a feature
     * release ({@code 1.8} is 8). The test compilation takes {@code <testRelease>} or
     * {@code maven.compiler.testRelease} over the release, and {@code <testTarget>} or
     * {@code maven.compiler.testTarget} over the target, when they are set. When a release is set, the last
     * {@code --release} compiler argument wins over it, since javac takes the last {@code --release} it is given and
     * the compiler passes the release ahead of the compiler arguments.
     *
     * @return the release, empty when neither a release nor a target is set, or when the one read is not a release
     *     this plugin understands
     */
    Optional<Integer> release() {
        Optional<Setting> configured = settings.testSetting(CompilerParameter.TEST_RELEASE)
            .or(() -> settings.setting(CompilerParameter.RELEASE));
        Optional<Setting> release = configured.isPresent()
            ? settings.arguments().last(JavacOption.RELEASE).or(() -> configured)
            : settings.testSetting(CompilerParameter.TEST_TARGET)
                .or(() -> settings.setting(CompilerParameter.TARGET));
        return release.map((Setting declared) -> featureVersion(declared.value()))
            .filter((Integer feature) -> feature > 0);
    }

    /**
     * The encoding javac reads the sources of this compilation in, which the generator reads the original sources
     * in and writes the generated ones in, as maven-compiler-plugin 3.15.0 and plexus-compiler-javac 2.16.2 hand it to
     * javac. The configured encoding is {@code <encoding>} or the {@code encoding} property, else
     * {@code project.build.sourceEncoding}, the default maven-compiler-plugin gives that parameter.
     *
     * <p>A javac that compiles inside Maven through the {@code javax.tools} API reads the sources through a file
     * manager the compiler opens in the configured encoding, which then wins over every {@code -encoding} javac is
     * given: the encoding is the configured one, else the value of the last {@code -encoding} compiler argument. There,
     * javac still writes the sources annotation processors generate in the last {@code -encoding} it is given, so
     * {@link #requireOneSourceEncoding} refuses one that names another charset than the configured encoding. A javac
     * the compiler forks, or runs inside Maven through {@code com.sun.tools.javac.Main}, as {@link #legacyJavacApi}
     * makes it, gets the configured encoding as an {@code -encoding} ahead of the compiler arguments, and takes the
     * last {@code -encoding} it is given: the encoding is the value of the last {@code -encoding} compiler argument,
     * else the configured one.</p>
     *
     * @param toolchains the component that resolves the {@code jdk} toolchains of this build, one of which makes the
     *     compiler fork javac
     * @param session the session the toolchains are resolved against
     * @return the name of the encoding, empty when the build names none. javac then reads the default charset of
     *     the JVM it runs in, which is UTF-8 from Java 18 on unless {@code file.encoding} names another, while the
     *     generator reads UTF-8.
     */
    Optional<EncodingName> encoding(ToolchainManager toolchains, MavenSession session) {
        Optional<Setting> configured = settings.encoding();
        Optional<Setting> argument = settings.arguments().last(JavacOption.ENCODING);
        Optional<Setting> read = javac(toolchains, session).forked() || legacyJavacApi()
            ? argument.or(() -> configured)
            : configured.or(() -> argument);
        return read.map(CompilerConfiguration::encodingName);
    }

    /** The encoding {@code setting} names. */
    private static EncodingName encodingName(Setting setting) {
        return new EncodingName(setting.value().toString());
    }

    /**
     * Refuses, for a javac that compiles inside Maven through the {@code javax.tools} API, a last {@code -encoding}
     * compiler argument that names another charset than the configured encoding, when this JVM supports both. That
     * javac reads every source, those the annotation processors generate included, through a file manager the
     * compiler opens in the configured encoding, but writes the sources an annotation processor generates in the last
     * {@code -encoding} it is given, so it would read them back in another charset than they were written in. That
     * garbles the characters the two charsets encode differently, or fails javac after the preparation has retired the
     * outputs of the previous compilation, as it does for the sources of the StateGraph processor, which are ASCII,
     * when one of the two charsets encodes ASCII otherwise, as UTF-16 does. A javac the compiler forks, or runs
     * through {@code com.sun.tools.javac.Main}, reads and writes in the last {@code -encoding}, and an alias of the
     * configured charset names that very charset, so none of them is refused.
     *
     * @param javac the javac this compilation runs, as {@link #requireAgreementWith} resolves it
     * @throws MojoExecutionException naming the configured encoding, the compiler argument and what reconciles them
     */
    void requireOneSourceEncoding(Javac javac) throws MojoExecutionException {
        Optional<Setting> configured = settings.encoding();
        Optional<Setting> argument = settings.arguments().last(JavacOption.ENCODING);
        if (javac.forked() || legacyJavacApi() || configured.isEmpty() || argument.isEmpty()) {
            return;
        }
        Optional<Charset> reads = encodingName(configured.get()).charset();
        Optional<Charset> writes = encodingName(argument.get()).charset();
        if (reads.isEmpty() || writes.isEmpty() || reads.equals(writes)) {
            return;
        }
        throw new MojoExecutionException(configured.get() + " and " + argument.get() + " of " + describeExecution()
            + " name two charsets for a javac that compiles inside Maven through the"
            + " javax.tools API: it reads every source in the configured encoding, those annotation processors generate"
            + " included, while it writes the sources an annotation processor generates in the last -encoding it is"
            + " given, so it would read them back in another charset than they were written in, which garbles the"
            + " characters the two charsets encode differently or fails the compilation after the preparation retired"
            + " the outputs of the previous one. Remove that -encoding from the compiler arguments of that execution,"
            + " or configure " + CompilerParameter.ENCODING.describeElement(argument.get().value()) + " for it.");
    }

    /**
     * Whether maven-compiler-plugin runs javac inside Maven through {@code com.sun.tools.javac.Main}, as its command
     * line runs it, rather than through the {@code javax.tools} API: when {@code <forceLegacyJavacApi>} or
     * {@code <forceJavacCompilerUse>}, or the property {@code maven.compiler.forceLegacyJavacApi} or
     * {@code maven.compiler.forceJavacCompilerUse} it is bound to, is {@code true}. maven-compiler-plugin 3.15.0 hands
     * plexus-compiler-javac 2.16.2 the two as one switch, which a forked javac ignores. That javac still runs in the
     * JVM running Maven, so it resolves relative paths as any javac inside Maven does.
     */
    private boolean legacyJavacApi() {
        return settings.isOn(CompilerParameter.FORCE_LEGACY_JAVAC_API)
            || settings.isOn(CompilerParameter.FORCE_JAVAC_COMPILER_USE);
    }

    /** The feature release {@code value} names, {@code 0} when it is not a release this plugin understands. */
    private static int featureVersion(SettingValue value) {
        String feature = value.value().startsWith("1.") ? value.value().substring(2) : value.value();
        try {
            return Integer.parseInt(feature.strip());
        } catch (NumberFormatException notAVersion) {
            return 0;
        }
    }

    /**
     * The javac this compilation runs, resolved the way maven-compiler-plugin resolves it.
     *
     * <p>That is the {@code <executable>} it forks when it forks one; else, unless an {@code <executable>} is
     * configured without a fork — which makes the compiler ignore every toolchain and compile inside Maven — the
     * first jdk toolchain that matches its {@code <jdkToolchain>}, or the toolchain selected for the build when none
     * matches or none is required, whose javac it forks; else the JDK running Maven. An empty
     * {@code <jdkToolchain/>} is a requirement every jdk toolchain meets, so it selects the first jdk toolchain of
     * the build, and a {@code <jdkToolchain>} that matches nothing is no failure of its own: the compiler falls back,
     * and so does this method. javac runs in a process of its own when the compiler forks it, as it does once it
     * selects a toolchain, and inside the JVM running Maven otherwise.</p>
     *
     * <p>The last JDK is exact when javac compiles inside Maven. A {@code <fork>} with neither an
     * {@code <executable>} nor a toolchain makes plexus-compiler-javac look javac up itself: first at
     * {@code java.home/bin/javac} on macOS, at {@code java.home/../sh/javac} on AIX and at
     * {@code java.home/../bin/javac} elsewhere; then, on every one of these platforms, at
     * {@code $JAVA_HOME/bin/javac} when that first location is no file; and last as a plain {@code javac} from the
     * {@code PATH} when {@code JAVA_HOME} gives none either. This method still names the JDK running Maven. That is
     * the JDK of the forked javac when javac is found at {@code java.home/bin/javac}, which only the macOS lookup
     * tries, or at {@code $JAVA_HOME/bin/javac} with {@code JAVA_HOME} naming the JDK running Maven, as it does when
     * {@code mvn} starts Maven through it.</p>
     */
    private Javac javac(ToolchainManager toolchains, MavenSession session) {
        Optional<Executable> executable = settings.setting(CompilerParameter.EXECUTABLE)
            .map((Setting configured) -> new Executable(configured.value().toString()));
        boolean fork = settings.isOn(CompilerParameter.FORK);
        if (executable.isPresent() && fork) {
            return new Javac(Jdk.home(executable.get(), basedir), "forks javac at " + executable.get(), true);
        }
        Optional<Toolchain> selected = Optional.empty();
        String selection = "";
        String fallback = "";
        if (executable.isEmpty()) {
            Optional<Map<String, String>> requirements = jdkToolchain();
            if (requirements.isPresent()) {
                List<Toolchain> candidates = toolchains.getToolchains(session, ToolchainType.JDK.value(),
                    requirements.get());
                boolean empty = requirements.get().isEmpty();
                if (candidates.isEmpty()) {
                    fallback = ", since " + (empty ? "its empty <jdkToolchain>" : "its jdk toolchain "
                        + requirements.get()) + " matches no toolchain of this build";
                } else {
                    selected = Optional.of(candidates.get(0));
                    selection = empty
                        ? "the first jdk toolchain of this build, as its empty <jdkToolchain> selects, "
                        : "the jdk toolchain " + requirements.get() + ", which selects ";
                }
            }
            if (selected.isEmpty()) {
                selected = Optional.ofNullable(
                    toolchains.getToolchainFromBuildContext(ToolchainType.JDK.value(), session));
                selection = ToolchainType.JDK.describeSelected() + ", ";
            }
        }
        Optional<Executable> javac = selected.flatMap(JdkTool.JAVAC::in);
        if (javac.isPresent()) {
            return new Javac(Jdk.home(javac.get(), basedir), "compiles with " + selection + javac.get() + fallback,
                true);
        }
        Path running = Jdk.running();
        return new Javac(running, "compiles with the JDK running Maven, at " + running + fallback,
            fork || selected.isPresent());
    }

    /**
     * Refuses a compilation that would not run the StateGraph annotation processor, as
     * {@link ProcessorPathRequirements#requireAnnotationProcessor} refuses it.
     */
    void requireAnnotationProcessor(MavenProject project, Javac javac) throws MojoExecutionException {
        ProcessorPathRequirements.requireAnnotationProcessor(this, project, javac);
    }

    /**
     * Refuses a compilation that can end without the classes the completion publishes while the build goes on:
     * {@code proc=only}, as the last {@code -proc:} option javac takes, runs the annotation processors and compiles
     * nothing, and {@code failOnError=false} lets a compilation javac rejected reach the completion. Either way the
     * preparation has retired the outputs of the previous cycle by then, and the completion would find no class of
     * this compilation to publish.
     *
     * @throws MojoExecutionException naming the setting that lets the compilation end without its classes
     */
    void requireCompiledClasses() throws MojoExecutionException {
        Optional<Setting> configured = settings.setting(CompilerParameter.PROC);
        Optional<Setting> proc = settings.processing();
        if (proc.isPresent() && ProcessingMode.of(proc.get().value()).equals(Optional.of(ProcessingMode.ONLY))) {
            throw compilesNothing(proc.get(), proc.equals(configured)
                ? leave(CompilerParameter.PROC, "unset, or set it to " + ProcessingMode.FULL)
                : ARGUMENT_REMOVAL_ADVICE);
        }
        Optional<Setting> failOnError = settings.setting(CompilerParameter.FAIL_ON_ERROR);
        if (failOnError.isPresent() && !failOnError.get().value().isTrue()) {
            throw new MojoExecutionException(failOnError.get() + " lets the build continue past a compilation "
                + describeExecution() + " rejects" + unsupported("the completion would find no classes to publish")
                + leaveOn(CompilerParameter.FAIL_ON_ERROR));
        }
    }

    /**
     * Refuses a compilation that compiles only part of its module. With {@code useIncrementalCompilation} false,
     * maven-compiler-plugin 3.15.0 hands javac only the sources its stale-source scanner selects, those whose class
     * file is missing or older than the source; with the default, {@code true}, it recompiles the whole module
     * whenever it compiles at all. The preparation retires only the outputs the previous cycle owned, so over the
     * class files of a previous build a compilation with the setting off would hand javac the generated sources
     * whose classes were retired but not the unchanged hand-written sources, whose class files survive, while the
     * annotation processor must see every declaration the index publishes.
     *
     * @throws MojoExecutionException naming the setting that switches {@code useIncrementalCompilation} off
     */
    void requireWholeModuleCompilation() throws MojoExecutionException {
        Optional<Setting> incremental = settings.setting(CompilerParameter.USE_INCREMENTAL_COMPILATION);
        if (incremental.isPresent() && !incremental.get().value().isTrue()) {
            throw new MojoExecutionException(incremental.get() + " makes " + describeExecution()
                + " compile only the sources whose class file is missing or older than the"
                + " source, which StateGraph does not support: the preparation retires only the outputs the previous"
                + " cycle owned, so over a previous build javac would compile the generated vocabulary without the"
                + " unchanged hand-written sources, whose class files survive, and the annotation processor would"
                + " miss declarations the index publishes. "
                + leaveOn(CompilerParameter.USE_INCREMENTAL_COMPILATION));
        }
    }

    /**
     * Refuses a compilation whose class files javac writes without the {@code SourceFile} attribute, through which
     * the completion attributes each class file to the source it was compiled from; without it the completion would
     * find no class of this compilation to publish, after the preparation retired the outputs of the previous one.
     *
     * <p>javac writes that attribute when it is given no {@code -g:} option, of which {@code -g:none} is one, or when
     * one of its {@code -g:} options lists {@code source}, whatever their order: it takes every one of them, not the
     * last. A plain {@code -g} is no such option. maven-compiler-plugin 3.15.0 passes {@code <debuglevel>}, or its
     * {@code maven.compiler.debuglevel} property, as {@code -g:<debuglevel>} ahead of the compiler arguments, but only
     * while {@code <debug>}, or {@code maven.compiler.debug}, is on, as it is by default: with it off it passes no
     * {@code -g} option at all. A {@code -g:} option javac cannot read, such as one that names an item in capitals,
     * is not refused: it fails the compilation before javac compiles anything, like any option javac does not
     * know.</p>
     *
     * @throws MojoExecutionException naming the settings that leave the attribute out
     */
    void requireSourceFileAttribute() throws MojoExecutionException {
        List<Setting> options = new ArrayList<>();
        boolean debug = settings.setting(CompilerParameter.DEBUG)
            .map((Setting on) -> on.value().isTrue()).orElse(true);
        if (debug) {
            settings.setting(CompilerParameter.DEBUGLEVEL).ifPresent(options::add);
        }
        options.addAll(settings.arguments().all(JoinedJavacOption.DEBUG));
        if (options.isEmpty()) {
            return;
        }
        for (Setting option : options) {
            Optional<Set<DebugItem>> items = DebugItem.listedIn(option.value());
            if (items.isEmpty() || items.get().contains(DebugItem.SOURCE)) {
                return;
            }
        }
        boolean one = options.size() == 1;
        String makes = options.stream().map(Setting::toString).collect(Collectors.joining(" and "))
            + (one ? " makes" : " make");
        throw new MojoExecutionException(CompilerExecutionOrder.describeLoss(makes
            + " javac write the class files of " + describeExecution() + " without"
            + " the SourceFile attribute, which javac writes only when it is given no -g: option or one that lists"
            + " source. StateGraph does not support that: the completion attributes each class file to the source it"
            + " was compiled from through that attribute, so it would find no class of this compilation to publish")
            + (one ? " Remove that setting" : " Remove those settings") + ", or have one -g: option list source, as"
            + " " + CompilerParameter.DEBUGLEVEL.describeElement(DebugItem.describeEvery()) + " does.");
    }

    /**
     * Refuses a compilation whose classes javac writes anywhere but the class output of the project, where the
     * completion reads them and would find no class of this compilation to publish, after the preparation retired
     * the outputs of the previous one.
     *
     * <p>maven-compiler-plugin 3.15.0 writes them to the {@code <outputDirectory>} of the execution, whose default is
     * the class output of the project, and which the main compilation also reads from its
     * {@code maven.compiler.outputDirectory} property; Maven resolves a relative one against the project directory.
     * The main compilation writes them below {@code META-INF/versions} of that directory, in the directory of its
     * release, when {@code <multiReleaseOutput>} is true. The compiler passes that directory to javac as a {@code -d}
     * ahead of the compiler arguments, and javac takes the last {@code -d} it is given, so a {@code -d} compiler
     * argument moves the classes too, and the index the annotation processor writes among them, to the directory it
     * names, resolved where javac runs. Directories are compared once their symbolic links are resolved, as
     * {@link #canonical} compares them.</p>
     *
     * @param request the request the calling goal generates for
     * @param javac the javac this compilation runs, as {@link #requireAgreementWith} resolves it
     * @throws MojoExecutionException naming the setting that moves the classes and where the project keeps them
     */
    void requireClassesOutput(StateGraphMojo.Request request, Javac javac) throws MojoExecutionException {
        Path expected = request.classesOutput().toAbsolutePath().normalize();
        boolean main = execution == CompilerExecution.MAIN;
        Optional<Setting> directory = settings.setting(execution.outputParameter(), File.class);
        String writes = " makes " + describeExecution() + " write its classes ";
        String consequence = CompilerExecutionOrder.describeLoss(", while StateGraph completes this compilation in "
            + expected + ", the class output of the project: the completion would find no class of this compilation to"
            + " publish there");
        if (directory.isPresent() && !canonical(absolute(directory.get().value())).equals(canonical(expected))) {
            throw new MojoExecutionException(directory.get() + writes
                + describeTarget(absolute(directory.get().value())) + consequence
                + " Leave " + CompilerParameter.OUTPUT_DIRECTORY + " unset for that execution,"
                + " or move the class output of the project itself with <" + (main ? "outputDirectory"
                : "testOutputDirectory") + "> in the <build> of the POM.");
        }
        Optional<Setting> versioned = main
            ? settings.setting(CompilerParameter.MULTI_RELEASE_OUTPUT)
            : Optional.empty();
        if (versioned.isPresent() && versioned.get().value().isTrue()) {
            Path versions = expected.resolve("META-INF").resolve("versions");
            Optional<Setting> release = settings.setting(CompilerParameter.RELEASE);
            throw new MojoExecutionException(versioned.get() + writes
                + (release.isPresent() ? describeTarget(versions.resolve(release.get().value().path()))
                    : "below " + versions)
                + consequence + " Remove " + CompilerParameter.MULTI_RELEASE_OUTPUT + " from that execution.");
        }
        Optional<Setting> destination = settings.arguments().last(JavacOption.CLASSES_DIRECTORY);
        if (destination.isPresent()) {
            Path written = whereJavacRuns(destination.get().value().path(), javac);
            if (!canonical(written).equals(canonical(expected))) {
                throw new MojoExecutionException(destination.get() + " of " + describeExecution()
                    + " makes javac write its classes to " + written + consequence + " " + ARGUMENT_REMOVAL_ADVICE);
            }
        }
    }

    /** Where the classes are written, for a message, when that is {@code directory} itself. */
    private static String describeTarget(Path directory) {
        return "to " + directory;
    }

    private MojoExecutionException compilesNothing(Setting setting, String remedy) {
        return new MojoExecutionException(setting + " makes " + describeExecution()
            + " run the annotation processors and compile nothing" + unsupported("javac would write no classes")
            + remedy);
    }

    /** Refuses what a message names before it, since {@code consequence} once the previous outputs are retired. */
    private static String unsupported(String consequence) {
        return ", which StateGraph does not support: the preparation would retire the outputs of the previous"
            + " compilation, and " + consequence + " in their place. ";
    }

    /** The advice to leave {@code parameter}, which is on by default, as it is. */
    private static String leaveOn(CompilerParameter parameter) {
        return leave(parameter, "at its default, true");
    }

    /** The advice to leave {@code parameter} as {@code wayDescription} says. */
    private static String leave(CompilerParameter parameter, String wayDescription) {
        return "Leave " + parameter + " " + wayDescription + ".";
    }

    /**
     * Refuses a compilation whose compiler arguments do not name the very manifest this request writes, which
     * is what makes the annotation processor read this generation and not a previous one.
     *
     * <p>The annotation processor opens the path it is given as it is, so a relative one is resolved against the
     * directory javac runs in: the project directory for a javac the compiler forks, which it starts there, and the
     * directory Maven was started in for a javac that compiles inside the JVM running Maven. In a build of several
     * modules that directory is not the directory of every module. The file javac reads and the manifest are compared
     * once their symbolic links are resolved, as {@link #canonical} compares them, since the working directory of the
     * JVM is named with its links resolved while a {@code -f} option can name the project directory through one.</p>
     *
     * @param request the request the calling goal generates for
     * @param javac the javac this compilation runs, as {@link #requireAgreementWith} resolves it
     * @throws MojoExecutionException printing the argument the execution must declare
     */
    void requireManifestArgument(StateGraphMojo.Request request, Javac javac) throws MojoExecutionException {
        Path expected = request.manifestFile();
        String option = JoinedJavacOption.MANIFEST.toString() + expected;
        Set<SettingValue> declared = new LinkedHashSet<>();
        for (Setting argument : settings.arguments().all(JoinedJavacOption.MANIFEST)) {
            declared.add(argument.value());
        }
        if (declared.isEmpty()) {
            throw new MojoExecutionException(describeExecution()
                + " declares no annotation manifest, so javac would compile without the vocabulary the"
                + " StateGraph generator wrote. Add this compiler argument to that execution: " + option);
        }
        for (SettingValue value : declared) {
            Path read = whereJavacRuns(value.path(), javac);
            if (!canonical(read).equals(canonical(expected))) {
                String resolved = value.path().isAbsolute() ? "" : javac.forked()
                    ? ", which javac, forked in the project directory, resolves to " + read
                    : ", which javac, compiling inside the JVM running Maven, resolves against the directory Maven"
                        + " was started in, to " + read;
                throw new MojoExecutionException(describeExecution()
                    + " reads the annotation manifest " + value + resolved
                    + ", while the StateGraph generator writes " + expected
                    + ". Declare exactly this compiler argument for that execution: " + option);
            }
        }
    }

    /**
     * Refuses a generated-sources directory other than the one the request retires from, since the sources the
     * annotation processor writes are owned outputs of this compilation. The two javac executions name that
     * directory with two different parameters, and each is read with its own. The compiler passes that directory to
     * javac as a {@code -s} ahead of the compiler arguments, and javac takes the last {@code -s} it is given, so a
     * {@code -s} compiler argument, resolved where javac runs, must name it as well. Directories are compared once
     * their symbolic links are resolved, as {@link #canonical} compares them.
     *
     * @param request the request the calling goal generates for
     * @param javac the javac this compilation runs, as {@link #requireAgreementWith} resolves it
     * @throws MojoExecutionException naming both directories
     */
    void requireProcessorSourcesOutput(StateGraphMojo.Request request, Javac javac) throws MojoExecutionException {
        CompilerParameter parameter = execution.generatedSourcesParameter();
        Optional<SettingValue> configured = settings.written(parameter);
        Path expected = request.processorSourcesOutput().toAbsolutePath().normalize();
        String owned = ", while StateGraph owns and retires " + expected + ". ";
        if (configured.isPresent() && !canonical(absolute(configured.get())).equals(canonical(expected))) {
            throw new MojoExecutionException(describeExecution()
                + " writes the sources of the annotation processor to " + configured.get() + owned
                + parameter.describeAdvice(expected) + ", or leave it unset.");
        }
        Optional<Setting> sources = settings.arguments().last(JavacOption.SOURCES_DIRECTORY);
        if (sources.isPresent()) {
            Path written = whereJavacRuns(sources.get().value().path(), javac);
            if (!canonical(written).equals(canonical(expected))) {
                throw new MojoExecutionException(sources.get() + " of " + describeExecution()
                    + " makes the annotation processor write its sources to " + written + owned
                    + ARGUMENT_REMOVAL_ADVICE);
            }
        }
    }

    /**
     * The patterns javac selects the sources of every root of this compilation with, as
     * {@link CompiledSources#sourcePatterns} reads them.
     */
    SourcePatterns sourcePatterns() {
        return CompiledSources.sourcePatterns(this);
    }

    /**
     * The source roots javac compiles when this execution declares {@code <compileSourceRoots>} of its own, as
     * {@link CompiledSources#compileSourceRoots} reads them.
     */
    Optional<List<Path>> compileSourceRoots() {
        return CompiledSources.compileSourceRoots(this);
    }

    /**
     * Refuses {@code <compileSourceRoots>} that leave out the directory the generator writes into, as
     * {@link CompiledSources#requireGeneratedSourcesCompiled} refuses them.
     */
    void requireGeneratedSourcesCompiled(StateGraphMojo.Request request) throws MojoExecutionException {
        CompiledSources.requireGeneratedSourcesCompiled(this, request);
    }

    /**
     * Refuses includes or excludes that leave out the carrier of this compilation, as
     * {@link CompiledSources#requireCarrierSelected} refuses them.
     */
    void requireCarrierSelected(StateGraphMojo.Request request) throws MojoExecutionException {
        CompiledSources.requireCarrierSelected(this, request);
    }

    /**
     * The setting that switched this compilation off, read the way maven-compiler-plugin reads the skip
     * parameter of its own goal.
     *
     * @return that setting, empty when javac compiles this source set
     */
    Optional<Setting> skip() {
        return settings.setting(execution.skipParameter()).filter((Setting skip) -> skip.value().isTrue());
    }

    /**
     * The requirements the compiler selects its own JDK with: empty when the execution declares no
     * {@code <jdkToolchain>}, and an empty map for one that declares no requirement, which maven-compiler-plugin still
     * hands the toolchain manager, as it hands it any other. Each value is evaluated as
     * {@link CompilerSettings#valueOf} evaluates it; one that is absent or evaluates to nothing becomes an empty text.
     */
    private Optional<Map<String, String>> jdkToolchain() {
        Optional<Xpp3Dom> toolchain = settings.element(CompilerParameter.JDK_TOOLCHAIN);
        if (toolchain.isEmpty()) {
            return Optional.empty();
        }
        Map<String, String> requirements = new LinkedHashMap<>();
        for (Xpp3Dom requirement : toolchain.get().getChildren()) {
            requirements.put(requirement.getName(),
                settings.valueOf(requirement).map(SettingValue::toString).orElse(""));
        }
        return Optional.of(Map.copyOf(requirements));
    }

    /**
     * The file a {@code java.io.File} parameter of the compiler names, as Maven aligns it to the project directory:
     * an absolute one as it is, a relative one against the project directory, normalized.
     */
    private Path absolute(SettingValue file) {
        Path candidate = file.path();
        return candidate.isAbsolute() ? candidate : basedir.resolve(candidate).normalize();
    }

    /**
     * The file a path that javac is given names, a relative one resolved against the directory javac runs in: the
     * project directory for a javac the compiler forks, which it starts there, and the working directory of the JVM
     * running Maven, which is the directory Maven was started in, for a javac that compiles inside that JVM.
     */
    Path whereJavacRuns(Path path, Javac javac) {
        if (path.isAbsolute()) {
            return path;
        }
        return javac.forked() ? basedir.resolve(path) : path.toAbsolutePath();
    }

    /**
     * {@code path} as an absolute path whose longest existing part is resolved as the file system resolves it, every
     * symbolic link first and every {@code ..} after it, as javac resolves the directory it writes into, with the rest
     * appended and normalized. Two names of one file or directory then compare equal, whether it exists yet or not:
     * the working directory of the JVM is named with its links resolved, while Maven keeps the name a {@code -f}
     * option gives the project directory, which can lead through a link.
     *
     * @param path a path
     * @return the path to compare it by, or its absolute, normalized form when no part of it can be read
     */
    static Path canonical(Path path) {
        Path absolute = path.toAbsolutePath();
        Path existing = absolute;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            return absolute.normalize();
        }
        try {
            return existing.toRealPath().resolve(existing.relativize(absolute)).normalize();
        } catch (IOException unreadable) {
            return absolute.normalize();
        }
    }

    /**
     * The javac one compilation runs, as maven-compiler-plugin selects it.
     *
     * @param home the home of the JDK that javac belongs to
     * @param description how the compiler selects that javac, as a failure names it after the execution: the javac it
     *     forks, the toolchain whose javac it compiles with, or the JDK running Maven
     * @param forked whether javac runs in a process of its own, which the compiler starts in the project directory,
     *     rather than inside the JVM running Maven
     */
    record Javac(Path home, String description, boolean forked) {
    }
}
