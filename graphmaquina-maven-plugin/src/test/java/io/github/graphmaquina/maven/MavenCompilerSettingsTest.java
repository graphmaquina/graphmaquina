package io.github.graphmaquina.maven;

import io.github.graphmaquina.name.ActionName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.github.graphmaquina.maven.BuildAssertions.assertBuildPublishesTheSameIndex;
import static io.github.graphmaquina.maven.BuildAssertions.assertNothingWasRetired;
import static io.github.graphmaquina.maven.BuildAssertions.assertRefusedBeforeAnythingIsRetired;
import static io.github.graphmaquina.maven.MavenFixture.MAIN_EXPORTS;
import static io.github.graphmaquina.maven.MavenFixture.TEST_EXPORTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Drives the packaged Maven plugin the way a consumer does: a real {@code mvn} process resolves it from the file
 * repository this build published to and runs its goals. Nothing here instantiates a Mojo.
 *
 * <p>These tests cover the settings of maven-compiler-plugin that the generator and the completion have to agree
 * with, and the ways Maven can give them: the release, source, target and encoding; the JDK, the toolchain and the
 * forked javac; the {@code debug}, {@code proc}, {@code failOnError} and {@code useIncrementalCompilation} settings,
 * which decide what javac writes for the completion to read; the output directories; the manifest argument
 * and the other compiler arguments, as a list, as the deprecated map and in an execution of their own; and settings
 * given as properties. The {@code .mavenrc} test is here because the tests about the JDK compare the compiler with
 * the JDK running Maven, which such a file could replace.</p>
 */
class MavenCompilerSettingsTest {

    /** Forks the javac of the JVM running Maven, which is where the generator runs when nothing else is selected. */
    private static final String FORKED_JAVAC =
            "<fork>true</fork><executable>${java.home}/bin/javac</executable>";

    /** Where the compiler arguments a test adds to the main compilation go. */
    private static final PomPlace MAIN_MANIFEST = PomPlace.manifestArgument(SourceSet.MAIN);

    /** The encoding {@link #accentedDomain} is kept in where a project is not kept in UTF-8. */
    private static final EncodingName LATIN_1 = new EncodingName("ISO-8859-1");

    /** The symbol generated for the action of {@link #accentedDomain}, its accents intact. */
    private static final ClassName APPROVE_RESUME = new ClassName("fx.ActionsRefs.ApproveRésumé");

    /** The file repository the Gradle build published every StateGraph artifact of this version to. */
    private final Path fixtureRepository = BuildProperty.FIXTURE_REPOSITORY.path();

    @TempDir
    Path tempDirectory;

    /**
     * The generator runs under the {@code java} the build selected for it, not under the default the JVM running
     * Maven provides. The selection is that very JDK reached through a link of its own — javac compiles inside
     * that JVM, so the generator must be on the same JDK — and only its path tells it apart from the default.
     */
    @Test
    void runsTheGeneratorUnderTheSelectedJavaExecutable() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        Path linked = Files.createSymbolicLink(tempDirectory.resolve("linked-jdk"), JavaHome.running().directory());
        Path selected = new JavaHome(linked).java();

        MavenResult result = fixture.run(MavenOption.DEBUG, MavenProperty.JAVA_EXECUTABLE.set(selected),
                MavenPhase.GENERATE_SOURCES);

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("running the StateGraph generator: " + selected + " -cp"),
                "the generator did not run under " + selected);
        assertTrue(fixture.exists(GenerationFile.ANNOTATION_MANIFEST.in(SourceSet.MAIN)));
        // The link leads out of the temporary directory, which JUnit warns about when it deletes that directory.
        Files.delete(linked);
    }

    /**
     * Maven converts the deprecated {@code <compilerArguments>} map into a sorted map, so maven-compiler-plugin
     * passes its entries by key, each key once with its last value, and the checks read them the same way: of two
     * manifest arguments the last one is the one javac reads, and of {@code proc:none} and {@code proc:full},
     * written in that order, javac gets {@code -proc:none} last, which is refused before anything is retired.
     */
    @Test
    void theCompilerArgumentsMapIsReadByKeyWithTheLastValueOfEachKey() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(new PomPlace("<arg>-Agraphmaquina.annotationManifest=${project.build.directory}/graphmaquina/"
                + "main/annotation-manifest.json</arg>\n"), "");
        fixture.addToPom(PomPlace.MAIN_COMPILATION,
                "\n              <compilerArguments>\n"
                        + "                <Agraphmaquina.annotationManifest>${project.build.directory}/graphmaquina/"
                        + "elsewhere/annotation-manifest.json</Agraphmaquina.annotationManifest>\n"
                        + "                <Agraphmaquina.annotationManifest>${project.build.directory}/graphmaquina/"
                        + "main/annotation-manifest.json</Agraphmaquina.annotationManifest>\n"
                        + "              </compilerArguments>");

        MavenResult last = fixture.run(MavenPhase.COMPILE);

        assertEquals(0, last.exitCode(), last.output());
        assertTrue(fixture.inventoryIsSealed(SourceSet.MAIN));
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        assertTrue(published.contains(SharedDomain.ORDERS), published::toString);

        fixture.editPom(new PomPlace("              </compilerArguments>"),
                "                <proc:none/>\n                <proc:full/>\n              </compilerArguments>");

        MavenResult sorted = fixture.run(MavenPhase.COMPILE);

        assertNotEquals(0, sorted.exitCode(), sorted.output());
        assertTrue(sorted.output().contains("the compiler argument -proc:none switches annotation processing off"),
                sorted.output());
        assertNothingWasRetired(fixture, published);
    }

    /**
     * A compiler setting that comes from a {@code maven.compiler.*} property is checked the same way as one
     * configured in XML, whether it is a release below Java 21 or a javac forked at another JDK, and a project
     * that configures no release at all is refused as well: the default source and target of
     * {@code maven-compiler-plugin} are far below what the generated vocabulary parses.
     */
    @Test
    void propertyConfiguredCompilerSettingsAreCheckedToo() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(PomPlace.RELEASE, "");
        fixture.addToPom(PomPlace.LOMBOK_VERSION, "\n    <maven.compiler.release>17</maven.compiler.release>");

        MavenResult property = fixture.run(MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, property.exitCode(), property.output());
        assertTrue(property.output().contains("compiles with maven.compiler.release=17"), property.output());

        // Back to the supported configuration, then take the release away entirely.
        fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(PomPlace.RELEASE, "");

        MavenResult absent = fixture.run(MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, absent.exitCode(), absent.output());
        assertTrue(absent.output().contains("configures no release"), absent.output());

        fixture = MavenFixture.basic(tempDirectory, fixtureRepository);

        MavenResult forked = fixture.run(MavenProperty.COMPILER_FORK.set(true),
                MavenProperty.COMPILER_EXECUTABLE.set("/nonexistent/javac"), MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, forked.exitCode(), forked.output());
        assertTrue(forked.output().contains("forks javac at /nonexistent/javac"), forked.output());
    }

    /**
     * A compiler property set both for the JVM running Maven and in the POM is read the way Maven evaluates the
     * compiler's own parameter: the property of the session wins over the property of the project, so the
     * release this check reads is the release javac compiles with.
     */
    @Test
    void aJvmSystemPropertyWinsOverTheProjectProperty() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(PomPlace.RELEASE, "");
        fixture.addToPom(PomPlace.LOMBOK_VERSION, "\n    <maven.compiler.release>17</maven.compiler.release>");
        // A project sets a system property of the JVM running its build here, as MAVEN_OPTS does.
        Path options = Files.createDirectories(fixture.projectDirectory().resolve(".mvn")).resolve("jvm.config");
        Files.writeString(options, "-Dmaven.compiler.release=21\n", StandardCharsets.UTF_8);

        MavenResult result = fixture.run(MavenPhase.COMPILE);

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(fixture.inventoryIsSealed(SourceSet.MAIN));
        assertTrue(fixture.exists(SharedDomain.COMPILED_ORDERS_GRAPH));
    }

    /**
     * Maven merges the configuration the compiler declares for all of its executions into each execution, and
     * a list the execution declares itself replaces the plugin's: the test compilation of this POM compiles
     * with its own arguments alone, so the main manifest the plugin level names is not one it reads.
     */
    @Test
    void anExecutionsCompilerArgumentsReplaceThoseOfThePlugin() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        String mainArguments = """
                          <compilerArgs>
                            <arg>-Agraphmaquina.annotationManifest=${project.build.directory}/graphmaquina/main/\
                annotation-manifest.json</arg>
                            <arg>-Xlint:all,-serial</arg>
                            <arg>-Werror</arg>
                          </compilerArgs>
                """;
        fixture.editPom(new PomPlace("""
                          <execution>
                            <id>default-compile</id>
                            <configuration>
                """ + mainArguments.indent(4) + """
                            </configuration>
                          </execution>
                """), "");
        fixture.addToPom(new PomPlace(PomPlace.RELEASE + "\n"), mainArguments);

        MavenResult result = fixture.run(MavenPhase.TEST_COMPILE);

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(fixture.inventoryIsSealed(SourceSet.MAIN));
        assertTrue(fixture.inventoryIsSealed(SourceSet.TEST));
    }

    /**
     * maven-compiler-plugin still passes the entries of the deprecated {@code <compilerArguments>} map to javac,
     * with a dash prepended to a key that has none, and the test compilation takes {@code <testCompilerArguments>}
     * over that map.
     * The checks of the generation read the same arguments: a manifest argument given only as an entry of the map
     * is the one javac reads, so both compilations build, and a {@code proc:none} entry switches annotation
     * processing off and is refused before anything is retired.
     */
    @Test
    void theCompilerArgumentsMapIsReadTheWayTheCompilerReadsIt() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        for (SourceSet sourceSet : SourceSet.values()) {
            fixture.editPom(new PomPlace("<arg>-Agraphmaquina.annotationManifest=${project.build.directory}/"
                    + "graphmaquina/" + sourceSet + "/annotation-manifest.json</arg>\n"), "");
        }
        fixture.addToPom(PomPlace.RELEASE, "\n"
                + "          <compilerArguments>\n"
                + "            <Agraphmaquina.annotationManifest>${project.build.directory}/graphmaquina/main/"
                + "annotation-manifest.json</Agraphmaquina.annotationManifest>\n"
                + "          </compilerArguments>");
        fixture.addToPom(PomPlace.TEST_COMPILATION,
                "\n              <testCompilerArguments>\n"
                        + "                <Agraphmaquina.annotationManifest>${project.build.directory}/graphmaquina/"
                        + "test/annotation-manifest.json</Agraphmaquina.annotationManifest>\n"
                        + "              </testCompilerArguments>");

        MavenResult mapped = fixture.run(MavenPhase.TEST_COMPILE);

        assertEquals(0, mapped.exitCode(), mapped.output());
        assertTrue(fixture.inventoryIsSealed(SourceSet.MAIN));
        assertTrue(fixture.inventoryIsSealed(SourceSet.TEST));
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        assertTrue(published.contains(SharedDomain.ORDERS), published::toString);
        fixture.addToPom(new PomPlace("<compilerArguments>\n"), "            <proc:none/>\n");

        MavenResult off = fixture.run(MavenPhase.TEST_COMPILE);

        assertNotEquals(0, off.exitCode(), off.output());
        assertTrue(off.output().contains("the compiler argument -proc:none switches annotation processing off for"
                + " the default-compile execution of maven-compiler-plugin"), off.output());
        assertNothingWasRetired(fixture, published);
    }

    /**
     * A compilation that can end without the classes the completion publishes is refused by the generation,
     * before the preparation retires anything: {@code failOnError=false} carries the build on past a
     * compilation javac rejected, and {@code proc=only}, as a parameter or as a compiler argument, runs the
     * annotation processors and compiles nothing.
     */
    @Test
    void aCompilationThatCanEndWithoutClassesIsRefusedBeforeAnythingIsRetired() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        assertEquals(0, fixture.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        Map<ClassName, String> broken = MavenFixture.domainSources();
        broken.put(new ClassName("fx.Broken"), """
                package fx;

                /** A declaration javac refuses, so the compilation of this fixture fails. */
                public final class Broken {

                    private final int count = "not a number";
                }
                """);
        fixture.writeSources(broken);

        MavenResult failOnError = fixture.run(MavenProperty.COMPILER_FAIL_ON_ERROR.set(false), MavenPhase.PACKAGE);

        assertNotEquals(0, failOnError.exitCode(), failOnError.output());
        assertTrue(failOnError.output().contains("maven.compiler.failOnError=false lets the build continue past a"
                + " compilation the default-compile execution of maven-compiler-plugin rejects"),
                failOnError.output());
        assertNothingWasRetired(fixture, published);

        MavenResult procOnly = fixture.run(MavenProperty.COMPILER_PROC.set("only"), MavenPhase.COMPILE);

        assertNotEquals(0, procOnly.exitCode(), procOnly.output());
        assertTrue(procOnly.output().contains("maven.compiler.proc=only makes the default-compile execution of"
                + " maven-compiler-plugin run the annotation processors and compile nothing"), procOnly.output());
        assertNothingWasRetired(fixture, published);

        fixture.addToPom(MAIN_MANIFEST, PomArgument.elements(PomArgument.PROC_ONLY));

        MavenResult argument = fixture.run(MavenPhase.COMPILE);

        assertNotEquals(0, argument.exitCode(), argument.output());
        assertTrue(argument.output().contains("the compiler argument -proc:only makes the default-compile"
                + " execution of maven-compiler-plugin run the annotation processors"), argument.output());
        assertTrue(argument.output().contains("Remove that argument from the configuration of that execution."),
                argument.output());
        assertNothingWasRetired(fixture, published);
    }

    /**
     * The completion attributes each class file to the source javac compiled it from through its {@code SourceFile}
     * attribute, which javac leaves out when it is given a {@code -g:} option and none of its {@code -g:} options,
     * whatever their order, lists {@code source}. maven-compiler-plugin passes {@code <debuglevel>} as such an option
     * while {@code <debug>} is on, as it is by default. A debug level or a compiler argument that leaves the attribute
     * out is refused by the generation, before anything is retired; {@code <debug>false</debug>}, which passes no
     * {@code -g} option at all, and a {@code -g:source} before a {@code -g:none} each build and publish.
     */
    @Test
    void aDebugSettingThatLeavesOutTheSourceFileIsRefusedBeforeAnythingIsRetired() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        assertEquals(0, fixture.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        fixture.addToPom(PomPlace.RELEASE, "\n          <debuglevel>lines,vars</debuglevel>");

        MavenResult level = fixture.run(MavenPhase.PACKAGE);

        assertNotEquals(0, level.exitCode(), level.output());
        assertTrue(level.output().contains("<debuglevel>lines,vars</debuglevel> makes javac write the class files of"
                + " the default-compile execution of maven-compiler-plugin without the SourceFile attribute"),
                level.output());
        assertNothingWasRetired(fixture, published);

        fixture.editPom(new PomPlace("<debuglevel>lines,vars</debuglevel>"),
                "<debug>false</debug>\n          <debuglevel>lines,vars</debuglevel>");

        MavenResult off = fixture.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, off, published);

        fixture.editPom(new PomPlace("\n          <debug>false</debug>\n          <debuglevel>lines,vars</debuglevel>"),
                "");
        String noDebug = PomArgument.elements(PomArgument.DEBUG_NONE);
        fixture.addToPom(MAIN_MANIFEST, noDebug);

        MavenResult none = fixture.run(MavenPhase.PACKAGE);

        assertNotEquals(0, none.exitCode(), none.output());
        assertTrue(none.output().contains("the compiler argument -g:none makes javac write the class files of the"
                + " default-compile execution of maven-compiler-plugin without the SourceFile attribute"),
                none.output());
        assertNothingWasRetired(fixture, published);

        fixture.editPom(new PomPlace(noDebug), PomArgument.elements(PomArgument.DEBUG_SOURCE, PomArgument.DEBUG_NONE));

        MavenResult source = fixture.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, source, published);
    }

    /**
     * With {@code useIncrementalCompilation} false, maven-compiler-plugin compiles only the sources whose class file
     * is missing or older than the source, so a build over the outputs of a previous one would hand javac the
     * vocabulary the preparation retired without the hand-written declarations the annotation processor must see.
     * The setting is refused by the generation before the preparation retires anything, whether the configuration
     * of the execution sets it or the {@code maven.compiler.useIncrementalCompilation} property does, and the
     * default, {@code true}, builds.
     */
    @Test
    void aCompilationOfStaleSourcesOnlyIsRefusedBeforeAnythingIsRetired() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        assertEquals(0, fixture.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        fixture.editPom(new PomPlace("<useIncrementalCompilation>true</useIncrementalCompilation>"),
                "<useIncrementalCompilation>false</useIncrementalCompilation>");

        MavenResult configured = fixture.run(MavenPhase.PACKAGE);

        assertNotEquals(0, configured.exitCode(), configured.output());
        assertTrue(fixture.exists(MAIN_EXPORTS), "the index of the previous build was retired:\n"
                + configured.output());
        assertNothingWasRetired(fixture, published);
        assertTrue(configured.output().contains("<useIncrementalCompilation>false</useIncrementalCompilation> makes"
                + " the default-compile execution of maven-compiler-plugin compile only the sources"),
                configured.output());
        assertTrue(configured.output().contains("Leave useIncrementalCompilation at its default, true."),
                configured.output());

        fixture.editPom(new PomPlace("<useIncrementalCompilation>false</useIncrementalCompilation>"), "");

        MavenResult property = fixture.run(MavenProperty.COMPILER_USE_INCREMENTAL_COMPILATION.set(false),
                MavenPhase.PACKAGE);

        assertNotEquals(0, property.exitCode(), property.output());
        assertTrue(property.output().contains("maven.compiler.useIncrementalCompilation=false makes the"
                + " default-compile execution of maven-compiler-plugin compile only the sources"), property.output());
        assertNothingWasRetired(fixture, published);

        MavenResult defaulted = fixture.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, defaulted, published);
    }

    /**
     * A compiler that would not run under the JDK of the generator, or under a release the generated
     * vocabulary does not compile with, stops the build with what disagrees and how to fix it.
     */
    @Test
    void aCompilerThatDisagreesWithTheGeneratorFailsTheBuild() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);

        fixture.editPom(PomPlace.RELEASE, release(17));
        MavenResult release = fixture.run(MavenPhase.GENERATE_SOURCES);
        assertNotEquals(0, release.exitCode(), release.output());
        assertTrue(release.output().contains("compiles with <release>17</release>"), release.output());
        fixture.editPom(new PomPlace(release(17)), release(21));

        String forked = "<fork>true</fork><executable>/opt/other-jdk/bin/javac</executable>";
        fixture.addToPom(PomPlace.RELEASE, forked);
        MavenResult forkedResult = fixture.run(MavenPhase.GENERATE_SOURCES);
        assertNotEquals(0, forkedResult.exitCode(), forkedResult.output());
        assertTrue(forkedResult.output().contains("forks javac at /opt/other-jdk/bin/javac"),
                forkedResult.output());
        fixture.editPom(new PomPlace(forked), "");

        fixture.addToPom(PomPlace.RELEASE, "<jdkToolchain><version>77</version></jdkToolchain>");
        Path declared = toolchainsDeclaring(JavaHome.fakeJdk(tempDirectory.resolve("jdk-77")));
        MavenResult toolchain = fixture.run(MavenOption.userToolchains(declared),
                MavenOption.installationToolchains(noToolchains()), MavenPhase.GENERATE_SOURCES);
        assertNotEquals(0, toolchain.exitCode(), toolchain.output());
        assertTrue(toolchain.output().contains("the jdk toolchain {version=77}, which selects "),
                toolchain.output());
        assertTrue(toolchain.output().contains("jdk-77"), toolchain.output());
        assertFalse(fixture.exists(GenerationFile.ANNOTATION_MANIFEST.in(SourceSet.MAIN)));
    }

    /**
     * javac forked at the {@code javac} of the very JDK the generator runs on is on the same JDK, whatever path
     * names it, so the build compiles.
     */
    @Test
    void aCompilerForkedAtTheJdkOfTheGeneratorCompiles() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.addToPom(PomPlace.RELEASE, FORKED_JAVAC);

        MavenResult result = fixture.run(MavenPhase.COMPILE);

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(fixture.inventoryIsSealed(SourceSet.MAIN));
        assertTrue(fixture.exists(SharedDomain.COMPILED_ORDERS_GRAPH));
    }

    /**
     * A javac that runs inside the JVM running Maven compiles on that JDK, so a generator configured to run on
     * another JDK is refused before anything is generated.
     */
    @Test
    void aGeneratorOnAnotherJdkThanJavacIsRefused() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        JavaHome other = JavaHome.fakeJdk(tempDirectory.resolve("other-jdk"));

        MavenResult result = fixture.run(MavenProperty.JAVA_EXECUTABLE.set(other.java()), MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("the default-compile execution of maven-compiler-plugin compiles with"
                + " the JDK running Maven"), result.output());
        assertTrue(result.output().contains("while the StateGraph generator runs under " + other.java()),
                result.output());
        assertFalse(fixture.exists(GenerationFile.ANNOTATION_MANIFEST.in(SourceSet.MAIN)));
    }

    /**
     * A {@code <jdkToolchain>} that matches no toolchain of the build is no disagreement: maven-compiler-plugin
     * then compiles with the toolchain selected for the build or, without one, on the JDK running Maven, which
     * is where the generator runs too.
     */
    @Test
    void aJdkToolchainThatMatchesNoToolchainFallsBackLikeTheCompiler() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.addToPom(PomPlace.RELEASE, "<jdkToolchain><version>21</version></jdkToolchain>");
        Path none = noToolchains();

        MavenResult result = fixture.run(MavenOption.userToolchains(none), MavenOption.installationToolchains(none),
                MavenPhase.COMPILE);

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(fixture.inventoryIsSealed(SourceSet.MAIN));
    }

    /**
     * An empty {@code <jdkToolchain/>} is a requirement every jdk toolchain meets, so maven-compiler-plugin forks the
     * javac of the first jdk toolchain of the build, as it would for any requirement that toolchain meets. The check
     * compares that javac with the JDK of the generator, and refuses it here, where it belongs to another JDK, before
     * anything is generated.
     */
    @Test
    void anEmptyJdkToolchainSelectsTheFirstJdkToolchainLikeTheCompiler() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.addToPom(PomPlace.RELEASE, "<jdkToolchain/>");
        JavaHome other = JavaHome.fakeJdk(tempDirectory.resolve("jdk-77"));

        MavenResult result = fixture.run(MavenOption.userToolchains(toolchainsDeclaring(other)),
                MavenOption.installationToolchains(noToolchains()), MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("the default-compile execution of maven-compiler-plugin compiles with the"
                + " first jdk toolchain of this build, as its empty <jdkToolchain> selects, "
                + other.javac()), result.output());
        assertFalse(fixture.exists(GenerationFile.ANNOTATION_MANIFEST.in(SourceSet.MAIN)));
    }

    /**
     * The generator parses sources with the jdk.compiler module and runs on Java 21 or later, so whatever
     * {@code java} it is given is checked before anything is generated: one with no javac beside it belongs to a
     * runtime, and one whose JDK declares an older Java in its release file is too old. Both are refused, although
     * either launcher would start the generator here, since both run the JDK of these tests.
     */
    @Test
    void theGeneratorIsStartedOnlyWithTheJavaOfAJdk21() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        JavaHome runtime = JavaHome.fakeRuntime(tempDirectory.resolve("runtime"));

        MavenResult result = fixture.run(MavenProperty.JAVA_EXECUTABLE.set(runtime.java()),
                MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("the configured <javaExecutable>, " + runtime.java()
                + ", has no javac beside it, so it belongs to a runtime, not a JDK"), result.output());

        JavaHome older = JavaHome.fakeJdk(tempDirectory.resolve("jdk-17"), "17.0.2");

        MavenResult old = fixture.run(MavenProperty.JAVA_EXECUTABLE.set(older.java()), MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, old.exitCode(), old.output());
        assertTrue(old.output().contains("the StateGraph generator needs Java 21 or later, but the configured"
                + " <javaExecutable>, " + older.java() + ", belongs to Java 17"), old.output());
        assertFalse(fixture.exists(GenerationFile.ANNOTATION_MANIFEST.in(SourceSet.MAIN)));
    }

    /**
     * A compiler configured to read another annotation manifest than the one the generator writes is refused
     * before anything is generated, with the argument that execution must declare.
     */
    @Test
    void aCompilerThatReadsAnotherManifestFailsTheBuild() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(new PomPlace("graphmaquina/main/annotation-manifest.json"),
                "graphmaquina/elsewhere/annotation-manifest.json");

        MavenResult result = fixture.run(MavenPhase.GENERATE_SOURCES);

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("graphmaquina/elsewhere/annotation-manifest.json"), result.output());
        assertTrue(result.output().contains("Declare exactly this compiler argument for that execution:"
                + " -Agraphmaquina.annotationManifest="), result.output());
        assertFalse(fixture.exists(GenerationFile.ANNOTATION_MANIFEST.in(SourceSet.MAIN)));
    }

    /**
     * javac resolves a relative manifest path against the directory it runs in. A javac that compiles inside Maven
     * runs in the directory Maven was started in, which in a multi-module build is the directory of the parent, not of
     * the module, while a forked javac runs in the directory of the module. The check resolves the path the same
     * way: in the module of a build started from its parent, a relative manifest path is refused before anything is
     * retired, naming the file javac would read, and the same path builds with a forked javac.
     */
    @Test
    void aRelativeManifestPathIsResolvedWhereJavacRuns() throws IOException {
        MavenFixture parent = MavenFixture.basic(tempDirectory, fixtureRepository);
        MavenFixture module = parent.module();
        assertEquals(0, parent.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = module.localExportsOf(MAIN_EXPORTS);
        parent.editPom(new PomPlace("-Agraphmaquina.annotationManifest=${project.build.directory}/graphmaquina/main/"),
                "-Agraphmaquina.annotationManifest=target/graphmaquina/main/");

        MavenResult inside = parent.run(MavenPhase.PACKAGE);

        assertNotEquals(0, inside.exitCode(), inside.output());
        assertTrue(inside.output().contains("reads the annotation manifest"
                + " target/graphmaquina/main/annotation-manifest.json, which javac, compiling inside the JVM running"
                + " Maven, resolves against the directory Maven was started in, to " + parent.projectDirectory()
                .toRealPath().resolve("target/graphmaquina/main/annotation-manifest.json")), inside.output());
        assertNothingWasRetired(module, published);

        parent.addToPom(PomPlace.RELEASE, FORKED_JAVAC);

        MavenResult forked = parent.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(module, forked, published);
    }

    /**
     * The completion reads the class output of the project, where javac writes the classes of a compilation unless its
     * compiler execution moves them: through {@code <outputDirectory>}, through the
     * {@code maven.compiler.outputDirectory} property, which only the main compilation reads, or through
     * {@code <multiReleaseOutput>}, which moves the classes of the main compilation below {@code META-INF/versions}.
     * Each is refused by the generation of that compilation before anything is retired, while an
     * {@code <outputDirectory>} that names the class output of the project, here relative to the project directory,
     * builds.
     */
    @Test
    void aCompilerThatWritesItsClassesElsewhereIsRefusedBeforeAnythingIsRetired() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.writeTestDomain();
        assertEquals(0, fixture.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        List<ClassName> testPublished = fixture.localExportsOf(TEST_EXPORTS);
        String elsewhere = "<outputDirectory>${project.build.directory}/elsewhere-classes</outputDirectory>";
        fixture.addToPom(PomPlace.MAIN_COMPILATION, "\n              " + elsewhere);

        MavenResult moved = fixture.run(MavenPhase.PACKAGE);

        assertRefusedBeforeAnythingIsRetired(fixture, published, moved,
                "/elsewhere-classes</outputDirectory> makes the default-compile execution of maven-compiler-plugin"
                        + " write its classes to ");

        fixture.editPom(new PomPlace(elsewhere), "<multiReleaseOutput>true</multiReleaseOutput>");

        MavenResult versioned = fixture.run(MavenPhase.PACKAGE);

        assertRefusedBeforeAnythingIsRetired(fixture, published, versioned,
                "<multiReleaseOutput>true</multiReleaseOutput> makes the default-compile execution of"
                        + " maven-compiler-plugin write its classes to ");

        String relative = "<outputDirectory>target/classes</outputDirectory>";
        fixture.editPom(new PomPlace("<multiReleaseOutput>true</multiReleaseOutput>"), relative);

        MavenResult same = fixture.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, same, published);

        fixture.editPom(new PomPlace("\n              " + relative), "");
        Path classes = fixture.projectDirectory().resolve("target/property-classes");

        MavenResult property = fixture.run(MavenProperty.COMPILER_OUTPUT_DIRECTORY.set(classes), MavenPhase.PACKAGE);

        assertRefusedBeforeAnythingIsRetired(fixture, published, property,
                "maven.compiler.outputDirectory=" + classes + " makes the default-compile execution of"
                        + " maven-compiler-plugin write its classes to ");

        fixture.addToPom(PomPlace.TEST_COMPILATION, "\n              "
                + "<outputDirectory>${project.build.directory}/elsewhere-test-classes</outputDirectory>");

        MavenResult tests = fixture.run(MavenPhase.PACKAGE);

        assertNotEquals(0, tests.exitCode(), tests.output());
        assertTrue(tests.output().contains("/elsewhere-test-classes</outputDirectory> makes the default-testCompile"
                + " execution of maven-compiler-plugin write its classes to "), tests.output());
        assertTrue(fixture.inventoryIsSealed(SourceSet.TEST));
        assertEquals(testPublished, fixture.localExportsOf(TEST_EXPORTS));
    }

    /**
     * Maven evaluates a parameter of the compiler before it hands it over, completing what the effective model leaves
     * for it, such as {@code ${session.executionRootDirectory}}, the directory the build was started in, and so does
     * the generation. An {@code <outputDirectory>} that names the class output of the project through that expression
     * builds and publishes, and so does the {@code maven.compiler.outputDirectory} property spelled the same way, while
     * one that names another directory through it is refused before anything is retired, naming the directory it
     * evaluates to.
     */
    @Test
    void anOutputDirectoryIsReadAsMavenEvaluatesIt() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        assertEquals(0, fixture.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        String classes = "<outputDirectory>${session.executionRootDirectory}/target/classes</outputDirectory>";
        fixture.addToPom(PomPlace.MAIN_COMPILATION, "\n              " + classes);

        MavenResult same = fixture.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, same, published);

        String elsewhere = "<outputDirectory>${session.executionRootDirectory}/target/elsewhere-classes"
                + "</outputDirectory>";
        fixture.editPom(new PomPlace(classes), elsewhere);

        MavenResult moved = fixture.run(MavenPhase.PACKAGE);

        assertNotEquals(0, moved.exitCode(), moved.output());
        Matcher refusal = Pattern.compile(Pattern.quote(elsewhere + " makes the default-compile execution of"
                + " maven-compiler-plugin write its classes to ") + "(.+?), while StateGraph completes")
                .matcher(moved.output());
        assertTrue(refusal.find(), moved.output());
        Path written = Path.of(refusal.group(1));
        assertEquals(fixture.projectDirectory().resolve("target").toRealPath(), written.getParent().toRealPath(),
                moved.output());
        assertEquals("elsewhere-classes", written.getFileName().toString(), moved.output());
        assertNothingWasRetired(fixture, published);

        fixture.editPom(new PomPlace("\n              " + elsewhere), "");

        MavenResult property = fixture.run(MavenProperty.COMPILER_OUTPUT_DIRECTORY.set(
                "${session.executionRootDirectory}/target/classes"), MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, property, published);
    }

    /**
     * javac takes the last {@code -d} and the last {@code -s} it is given, and maven-compiler-plugin passes its own
     * ahead of the compiler arguments. A {@code -d} compiler argument therefore moves the classes, and the index the
     * annotation processor publishes beside them, away from the class output the completion reads, and a {@code -s}
     * one moves the sources that processor writes away from the directory the preparation retires them from. Either
     * is refused before anything is retired, while a {@code -d} and a {@code -s} that name the directories of the
     * project build, and so does a relative {@code -d} that names the class output through a symbolic link followed
     * by {@code ..}, which javac resolves as the file system does: the link first, then the {@code ..}. That part is
     * aborted where symbolic links cannot be created.
     */
    @Test
    void outputArgumentsThatMoveWhatJavacWritesAreRefusedBeforeAnythingIsRetired() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        assertEquals(0, fixture.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        String classes = PomArgument.elements(PomArgument.classOutput("${project.build.directory}/elsewhere-classes"));
        fixture.addToPom(MAIN_MANIFEST, classes);

        MavenResult moved = fixture.run(MavenPhase.PACKAGE);

        assertRefusedBeforeAnythingIsRetired(fixture, published, moved,
                "/elsewhere-classes of the default-compile execution of maven-compiler-plugin makes javac write its"
                        + " classes to ");

        String sources = PomArgument.elements(PomArgument.sourceOutput("${project.build.directory}/elsewhere-sources"));
        fixture.editPom(new PomPlace(classes), sources);

        MavenResult generated = fixture.run(MavenPhase.PACKAGE);

        assertRefusedBeforeAnythingIsRetired(fixture, published, generated,
                "/elsewhere-sources of the default-compile execution of maven-compiler-plugin makes the annotation"
                        + " processor write its sources to ");

        String same = PomArgument.elements(PomArgument.classOutput("${project.build.outputDirectory}"),
                PomArgument.sourceOutput("${project.build.directory}/generated-sources/annotations"));
        fixture.editPom(new PomPlace(sources), same);

        MavenResult kept = fixture.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, kept, published);

        Path inner = Files.createDirectories(fixture.projectDirectory().resolve("target/inner"));
        SymbolicLinks.createOrAbort(fixture.projectDirectory().resolve("inner"), inner);
        fixture.editPom(new PomPlace(same), PomArgument.elements(PomArgument.classOutput("inner/../classes")));

        MavenResult linked = fixture.run(MavenPhase.PACKAGE);

        assertBuildPublishesTheSameIndex(fixture, linked, published);
    }

    /**
     * javac reads the sources of a project in the encoding the compiler is given, which defaults to
     * {@code project.build.sourceEncoding}, and at the release it compiles for, so the generator is told both: an
     * accented identifier of a project kept in ISO-8859-1 reaches the generated vocabulary intact.
     */
    @Test
    void passesTheSourceEncodingAndTheReleaseOfTheProjectToTheGenerator() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(PomPlace.SOURCE_ENCODING,
                "<project.build.sourceEncoding>ISO-8859-1</project.build.sourceEncoding>");
        fixture.writeSources(accentedDomain(), StandardCharsets.ISO_8859_1);

        MavenResult result = fixture.run(MavenPhase.PACKAGE);

        assertEquals(0, result.exitCode(), result.output());
        assertEquals("21", fixture.requestValue(SourceSet.MAIN, RequestMember.RELEASE));
        assertEquals("ISO-8859-1", fixture.requestValue(SourceSet.MAIN, RequestMember.ENCODING));
        assertTrue(fixture.localExports().contains(APPROVE_RESUME), result.output());
    }

    /**
     * The encoding the compiler is configured with wins over the one of the project, and a compiler that names no
     * release compiles for its target, so the generator is told those.
     *
     * <p>The javac of JDK 25 warns at {@code -source 21} without {@code --release} that the location of system
     * modules is not set, since 21 is below its own release, and {@code -Werror} would turn that into a failure.
     * Both compilations of this fixture therefore turn off javac's {@code options} lint, which that warning belongs
     * to, so the test passes on JDK 25 as well.</p>
     */
    @Test
    void passesTheEncodingAndTheTargetOfTheCompilerToTheGenerator() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(PomPlace.RELEASE, "<source>21</source>\n"
                + "          <target>21</target>\n"
                + "          <encoding>ISO-8859-1</encoding>");
        for (SourceSet sourceSet : SourceSet.values()) {
            fixture.addToPom(new PomPlace(PomPlace.manifestArgument(sourceSet)
                    + "\n                <arg>-Xlint:all,-serial"), ",-options");
        }
        fixture.writeSources(accentedDomain(), StandardCharsets.ISO_8859_1);

        MavenResult result = fixture.run(MavenPhase.PACKAGE);

        assertEquals(0, result.exitCode(), result.output());
        assertEquals("21", fixture.requestValue(SourceSet.MAIN, RequestMember.RELEASE));
        assertEquals("ISO-8859-1", fixture.requestValue(SourceSet.MAIN, RequestMember.ENCODING));
        assertTrue(fixture.localExports().contains(APPROVE_RESUME), result.output());
    }

    /**
     * A javac that compiles inside Maven reads the sources through a file manager maven-compiler-plugin opens in the
     * encoding it is configured with, which then wins over every {@code -encoding} compiler argument, and without one
     * in the last {@code -encoding} compiler argument. The generator is told the encoding javac reads in either way: an
     * accented identifier of a project kept in ISO-8859-1 reaches the generated vocabulary intact, whether the project
     * names no encoding and passes {@code -encoding ISO-8859-1}, or names ISO-8859-1 and passes
     * {@code -encoding latin1}, an alias of that charset, the request then naming the configured ISO-8859-1.
     */
    @Test
    void aJavacInsideMavenReadsTheConfiguredEncodingElseTheLastEncodingArgument() throws IOException {
        MavenFixture argument = fixtureIn("argument");
        argument.editPom(PomPlace.SOURCE_ENCODING, "");
        argument.addToPom(MAIN_MANIFEST, encodingArgument(LATIN_1));
        MavenFixture configured = fixtureIn("configured");
        configured.editPom(PomPlace.SOURCE_ENCODING,
                "<project.build.sourceEncoding>ISO-8859-1</project.build.sourceEncoding>");
        configured.addToPom(MAIN_MANIFEST, encodingArgument(new EncodingName("latin1")));

        for (MavenFixture fixture : List.of(argument, configured)) {
            fixture.writeSources(accentedDomain(), StandardCharsets.ISO_8859_1);

            MavenResult result = fixture.run(MavenPhase.PACKAGE);

            assertEquals(0, result.exitCode(), result.output());
            assertEquals("ISO-8859-1", fixture.requestValue(SourceSet.MAIN, RequestMember.ENCODING));
            assertTrue(fixture.localExports().contains(APPROVE_RESUME), result.output());
        }
    }

    /**
     * {@code <forceJavacCompilerUse>} or {@code maven.compiler.forceLegacyJavacApi} keeps javac inside Maven but runs
     * it through {@code com.sun.tools.javac.Main}, which reads and writes every source in the last {@code -encoding} it
     * is given, as a forked javac does. A project kept in ISO-8859-1 whose {@code project.build.sourceEncoding} says
     * UTF-8 builds with {@code -encoding ISO-8859-1} as a compiler argument, either way: the generator is told
     * ISO-8859-1, and the accented identifier reaches the generated vocabulary intact.
     */
    @Test
    void aForcedLegacyJavacReadsTheLastEncodingArgumentLikeAForkedOne() throws IOException {
        MavenFixture configured = fixtureIn("configured");
        configured.addToPom(PomPlace.RELEASE, "<forceJavacCompilerUse>true</forceJavacCompilerUse>");
        MavenFixture property = fixtureIn("property");

        for (MavenFixture fixture : List.of(configured, property)) {
            fixture.addToPom(MAIN_MANIFEST, encodingArgument(LATIN_1));
            fixture.writeSources(accentedDomain(), StandardCharsets.ISO_8859_1);

            MavenResult result = fixture == configured
                    ? fixture.run(MavenPhase.PACKAGE)
                    : fixture.run(MavenProperty.COMPILER_FORCE_LEGACY_JAVAC_API.set(true), MavenPhase.PACKAGE);

            assertEquals(0, result.exitCode(), result.output());
            assertEquals("ISO-8859-1", fixture.requestValue(SourceSet.MAIN, RequestMember.ENCODING));
            assertTrue(fixture.localExports().contains(APPROVE_RESUME), result.output());
        }
    }

    /**
     * A javac that compiles inside Maven reads every source, those the annotation processors generate included, in the
     * encoding maven-compiler-plugin is configured with, but writes the sources an annotation processor generates in
     * the last {@code -encoding} it is given, so it would read them back in another charset than they were written in:
     * here the StateGraph processor's sources, written in UTF-16 and read back in UTF-8, would fail javac after the
     * preparation retired the previous outputs. An {@code -encoding} compiler argument that names another charset than
     * the configured encoding is therefore refused by the generation, before anything is retired, while one that names
     * an alias of the configured charset builds.
     */
    @Test
    void anEncodingArgumentThatDisagreesWithTheConfiguredEncodingInsideMavenIsRefusedBeforeAnythingIsRetired()
            throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.writeSources(accentedDomain(), StandardCharsets.UTF_8);
        assertEquals(0, fixture.run(MavenPhase.PACKAGE).exitCode());
        List<ClassName> published = fixture.localExportsOf(MAIN_EXPORTS);
        String utf16 = encodingArgument(new EncodingName("UTF-16"));
        fixture.addToPom(MAIN_MANIFEST, utf16);

        MavenResult refused = fixture.run(MavenPhase.PACKAGE);

        assertNotEquals(0, refused.exitCode(), refused.output());
        assertTrue(refused.output().contains("project.build.sourceEncoding=UTF-8 and the compiler argument -encoding"
                + " UTF-16 of the default-compile execution of maven-compiler-plugin name two charsets for a javac that"
                + " compiles inside Maven"), refused.output());
        assertTrue(refused.output().contains("Remove that -encoding from the compiler arguments of that execution, or"
                + " configure <encoding>UTF-16</encoding> for it."), refused.output());
        assertNothingWasRetired(fixture, published);

        fixture.editPom(new PomPlace(utf16), encodingArgument(new EncodingName("utf8")));

        MavenResult alias = fixture.run(MavenPhase.PACKAGE);

        assertEquals(0, alias.exitCode(), alias.output());
        assertEquals("UTF-8", fixture.requestValue(SourceSet.MAIN, RequestMember.ENCODING));
        assertTrue(fixture.localExports().contains(APPROVE_RESUME), alias.output());
    }

    /**
     * A javac that maven-compiler-plugin forks gets the encoding the compiler is configured with as an
     * {@code -encoding} ahead of the compiler arguments, and takes the last one, so an {@code -encoding} compiler
     * argument wins over the configured encoding, and the generator is told that one: a project kept in ISO-8859-1
     * whose {@code project.build.sourceEncoding} says UTF-8 builds with a forked javac given
     * {@code -encoding ISO-8859-1}, its accented identifier intact.
     */
    @Test
    void aForkedJavacReadsTheLastEncodingArgumentOverTheConfiguredEncoding() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.addToPom(PomPlace.RELEASE, FORKED_JAVAC);
        fixture.addToPom(MAIN_MANIFEST, encodingArgument(LATIN_1));
        fixture.writeSources(accentedDomain(), StandardCharsets.ISO_8859_1);

        MavenResult result = fixture.run(MavenPhase.PACKAGE);

        assertEquals(0, result.exitCode(), result.output());
        assertEquals("ISO-8859-1", fixture.requestValue(SourceSet.MAIN, RequestMember.ENCODING));
        assertTrue(fixture.localExports().contains(APPROVE_RESUME), result.output());
    }

    /**
     * The test compilation of maven-compiler-plugin compiles at {@code <testRelease>} when one is set, else at
     * {@code <release>}, and takes {@code <testSource>} and {@code <testTarget>} over {@code <source>} and
     * {@code <target>} the same way. A test release or test source below Java 21 is therefore refused by the
     * {@code generate-test} goal, the one goal of the test compilation that checks the compiler, before the test
     * request is written, even when the main compilation is at Java 21, and the refusal names the setting that wins
     * and one that fixes it. The two generation goals run on their own, so no javac runs, whatever JDK runs these
     * tests.
     */
    @Test
    void theGenerateTestGoalRefusesATestReleaseOrATestSourceBelowJava21() throws IOException {
        MavenFixture released = fixtureWithTestRelease(21, 17);
        MavenFixture targeted = fixtureWithTestTarget(21, 17);

        MavenResult release = released.run(StateGraphGoal.GENERATE.byCoordinates(),
                StateGraphGoal.GENERATE_TEST.byCoordinates());
        MavenResult source = targeted.run(StateGraphGoal.GENERATE.byCoordinates(),
                StateGraphGoal.GENERATE_TEST.byCoordinates());

        assertNotEquals(0, release.exitCode(), release.output());
        assertTrue(release.output().contains("the default-testCompile execution of maven-compiler-plugin compiles"
                + " with <testRelease>17</testRelease>"), release.output());
        assertTrue(release.output().contains("Configure <testRelease>21</testRelease> for that execution."),
                release.output());
        assertNotEquals(0, source.exitCode(), source.output());
        assertTrue(source.output().contains("the default-testCompile execution of maven-compiler-plugin compiles"
                + " with <testSource>17</testSource>"), source.output());
        assertTrue(source.output().contains("Configure <release>21</release> for that execution."),
                source.output());
        for (MavenFixture fixture : List.of(released, targeted)) {
            assertEquals("21", fixture.requestValue(SourceSet.MAIN, RequestMember.RELEASE));
            assertFalse(fixture.exists(GenerationFile.REQUEST.in(SourceSet.TEST)));
        }
    }

    /**
     * javac takes the last {@code --release} it is given, and maven-compiler-plugin passes the release it is configured
     * with ahead of the compiler arguments, so a {@code --release} compiler argument is the release javac compiles at.
     * The {@code generate} goal checks that release and the request carries it: a {@code --release 17} argument beside
     * {@code <release>21</release>} is refused before the request is written, naming the argument and what fixes it,
     * and a {@code --release=21} argument beside {@code <release>17</release>} is accepted, the request carrying 21.
     * Only the generation runs, so no javac does.
     */
    @Test
    void aReleaseCompilerArgumentWinsOverTheConfiguredRelease() throws IOException {
        MavenFixture lowered = fixtureIn("lowered");
        lowered.addToPom(MAIN_MANIFEST, "<arg>--release</arg><arg>17</arg>");
        MavenFixture raised = fixtureIn("raised");
        raised.editPom(PomPlace.RELEASE, release(17));
        raised.addToPom(MAIN_MANIFEST, "<arg>--release=21</arg>");

        MavenResult refused = lowered.run(StateGraphGoal.GENERATE.byCoordinates());
        MavenResult accepted = raised.run(StateGraphGoal.GENERATE.byCoordinates());

        assertNotEquals(0, refused.exitCode(), refused.output());
        assertTrue(refused.output().contains("the default-compile execution of maven-compiler-plugin compiles with the"
                + " compiler argument --release 17, but the vocabulary the StateGraph generator emits needs Java 21 or"
                + " later. Give that argument a release of 21 or later, or remove it."), refused.output());
        assertFalse(lowered.exists(GenerationFile.REQUEST.in(SourceSet.MAIN)));
        assertEquals(0, accepted.exitCode(), accepted.output());
        assertEquals("21", raised.requestValue(SourceSet.MAIN, RequestMember.RELEASE));
    }

    /**
     * The {@code generate-test} goal checks the release of the test compilation alone: a {@code <testRelease>} of
     * Java 21 is what the test compilation compiles at, whatever older release the main compilation is configured
     * with, and so is a {@code <testTarget>} of Java 21 over an older {@code <target>}. The {@code generate-test}
     * goal accepts both, and the test request carries 21 rather than the older release or target.
     */
    @Test
    void theGenerateTestGoalAcceptsATestReleaseOrTestTargetOfJava21OverAnOlderOne() throws IOException {
        for (MavenFixture fixture : List.of(fixtureWithTestRelease(17, 21), fixtureWithTestTarget(17, 21))) {
            fixture.writeTestDomain();

            MavenResult result = fixture.run(StateGraphGoal.GENERATE_TEST.byCoordinates());

            assertEquals(0, result.exitCode(), result.output());
            assertEquals("21", fixture.requestValue(SourceSet.TEST, RequestMember.RELEASE));
            assertTrue(fixture.exists(Path.of("target/generated-test-sources/graphmaquina/fxt/TicketsGraph.java")));
        }
    }

    /**
     * The request of the test compilation carries the release that compilation uses, {@code <testRelease>} over
     * {@code <release>} and {@code <testTarget>} over {@code <target>}, while the main request keeps the main
     * release. Both have to be Java 21 or later, so telling them apart needs a later release, and a JDK that
     * compiles at it. The two generation goals run on their own, so no javac runs: on a later JDK, javac compiling
     * the main sources of the second fixture at {@code -source 21} warns that the location of system modules is not
     * set, and {@code -Werror} turns that into a failure. The test is skipped on a JDK below 22, since a javac of
     * JDK 21 compiles at no release above 21.
     */
    @Test
    void theTestRequestCarriesTheReleaseOfTheTestCompilation() throws IOException {
        assumeTrue(Runtime.version().feature() >= 22, "a JDK 21 javac compiles at no release above 21");
        for (MavenFixture fixture : List.of(fixtureWithTestRelease(21, 22), fixtureWithTestTarget(21, 22))) {
            MavenResult result = fixture.run(StateGraphGoal.GENERATE.byCoordinates(),
                    StateGraphGoal.GENERATE_TEST.byCoordinates());

            assertEquals(0, result.exitCode(), result.output());
            assertEquals("21", fixture.requestValue(SourceSet.MAIN, RequestMember.RELEASE));
            assertEquals("22", fixture.requestValue(SourceSet.TEST, RequestMember.RELEASE), result.output());
        }
    }

    /**
     * The generator parses the sources at the release the request carries. The release after the one of the JDK the
     * build runs on is one no javac of that JDK reads, so the generator refuses it by its number; a generator that did
     * not find the release in the request would parse the sources at release 21 instead, and the build would go on.
     */
    @Test
    void theGeneratorReadsTheSourcesAtTheReleaseOfTheRequest() throws IOException {
        int unsupported = Runtime.version().feature() + 1;
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        fixture.editPom(PomPlace.RELEASE, release(unsupported));

        MavenResult result = fixture.run(StateGraphGoal.GENERATE.byCoordinates());

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("the StateGraph generator failed with status"), result.output());
        assertTrue(result.output().contains("release version " + unsupported + " not supported"), result.output());
    }

    /**
     * {@code mvn} reads a {@code .mavenrc} from the home directory, which may export another {@code JAVA_HOME};
     * every fixture build runs on the JDK of these tests whatever such a file says, since the JDK they reason
     * about is that one.
     */
    @Test
    void aMavenrcCannotReplaceTheJdkOfAFixtureBuild() throws IOException {
        MavenFixture fixture = MavenFixture.basic(tempDirectory, fixtureRepository);
        Path home = Files.createDirectories(tempDirectory.resolve("home"));
        Files.writeString(home.resolve(".mavenrc"), "echo MAVENRC-WAS-READ\nJAVA_HOME='"
                + tempDirectory.resolve("no-such-jdk") + "'\n", StandardCharsets.UTF_8);

        MavenResult result = fixture.run(Map.of(EnvironmentVariable.HOME, home.toString()), MavenPhase.COMPILE);

        assertEquals(0, result.exitCode(), result.output());
        assertFalse(result.output().contains("MAVENRC-WAS-READ"), result.output());
    }

    /** The domain with its action spelled with an accent, as a project kept in ISO-8859-1 may spell it. */
    private static Map<ClassName, String> accentedDomain() {
        Map<ClassName, String> sources = MavenFixture.domainSources();
        sources.put(SharedDomain.ACTIONS, """
                package fx;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the graph, whose action approves a résumé. */
                public final class Actions {

                    @GraphAction
                    public ActionOutcome approveRésumé(TransitionContext<Order, Status, Transition> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        sources.put(SharedDomain.ORDERS, MavenFixture.orders(SharedDomain.ORDERS, new ActionName("approveRésumé")));
        return sources;
    }

    /** The {@code <release>} that compiles at {@code version}. */
    private static String release(int version) {
        return "<release>" + version + "</release>";
    }

    /** The {@code -encoding} argument that names {@code encoding}, as {@code <arg>} elements on one line. */
    private static String encodingArgument(EncodingName encoding) {
        return "<arg>-encoding</arg><arg>" + encoding + "</arg>";
    }

    /** A project of its own in the directory {@code name} of the temporary one, for a test that builds several. */
    private MavenFixture fixtureIn(String name) throws IOException {
        return MavenFixture.basic(Files.createDirectories(tempDirectory.resolve(name)), fixtureRepository);
    }

    /** A project that compiles at {@code release}, and its tests at {@code testRelease}. */
    private MavenFixture fixtureWithTestRelease(int release, int testRelease) throws IOException {
        MavenFixture fixture = fixtureIn("released");
        fixture.editPom(PomPlace.RELEASE,
                release(release) + "\n          <testRelease>" + testRelease + "</testRelease>");
        return fixture;
    }

    /** A project whose source and target are {@code release}, and those of its tests {@code testRelease}. */
    private MavenFixture fixtureWithTestTarget(int release, int testRelease) throws IOException {
        MavenFixture fixture = fixtureIn("targeted");
        fixture.editPom(PomPlace.RELEASE, "<source>" + release + "</source>\n"
                + "          <target>" + release + "</target>\n"
                + "          <testSource>" + testRelease + "</testSource>\n"
                + "          <testTarget>" + testRelease + "</testTarget>");
        return fixture;
    }

    /**
     * A toolchains file that declares {@code jdk} as the one jdk toolchain, of version {@code 77}. A build given it and
     * {@link #noToolchains}, one for the user and the other for the installation level, sees exactly this toolchain,
     * whatever the machine running the tests declares.
     */
    private Path toolchainsDeclaring(JavaHome jdk) throws IOException {
        return toolchains(Path.of("toolchains.xml"), """
                  <toolchain>
                    <type>jdk</type>
                    <provides><version>77</version></provides>
                    <configuration><jdkHome>%s</jdkHome></configuration>
                  </toolchain>
                """.formatted(jdk.directory()));
    }

    /** A toolchains file that declares none. */
    private Path noToolchains() throws IOException {
        return toolchains(Path.of("no-toolchains.xml"), "");
    }

    /** Writes the toolchains file {@code name} with the elements {@code declared}. */
    private Path toolchains(Path name, String declared) throws IOException {
        Path file = tempDirectory.resolve(name);
        Files.writeString(file, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<toolchains>\n" + declared
                + "</toolchains>\n", StandardCharsets.UTF_8);
        return file;
    }
}
