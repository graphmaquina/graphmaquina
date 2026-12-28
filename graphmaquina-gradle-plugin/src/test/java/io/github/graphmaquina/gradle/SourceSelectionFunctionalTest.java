package io.github.graphmaquina.gradle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.github.graphmaquina.gradle.FixtureSourceSet.MAIN;
import static io.github.graphmaquina.gradle.FixtureTask.COMPILE_JAVA;
import static io.github.graphmaquina.gradle.FixtureTask.GENERATE;
import static io.github.graphmaquina.gradle.FixtureTask.JAR;
import static io.github.graphmaquina.gradle.OrderNames.ORDERS_GRAPH;
import static io.github.graphmaquina.gradle.PluginFixture.FIXTURE_REPOSITORY;
import static io.github.graphmaquina.gradle.PluginFixture.MAIN_PENDING_INVENTORY;
import static io.github.graphmaquina.gradle.PluginFixture.PREPARATION_NEVER_RAN;
import static io.github.graphmaquina.gradle.RequestField.SOURCES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Functional tests driving the StateGraph Gradle plugin through TestKit over which sources a build hands to the
 * generator: what the source set and the compilation task include, exclude and filter, what Gradle's default
 * excludes leave out, and the refusals that say how to give a source to the source set instead.
 */
class SourceSelectionFunctionalTest {

    /** A type of a draft that does not parse, in a package a build leaves out. */
    private static final TypeName DRAFT = new TypeName("fx.drafts.Draft");

    /** A type of a draft that does not parse, outside the package {@code fx}. */
    private static final TypeName OTHER_DRAFT = new TypeName("other.Draft");

    /** A machine of the package {@code fx} that a build leaves out. */
    private static final TypeName LEGACY = new TypeName("fx.Legacy");

    /** A hand-written type named like the generated {@code fx.OrderRefs}, in a package that ends like its own. */
    private static final TypeName HAND_WRITTEN_REFS = new TypeName("legacy.fx.OrderRefs");

    /** The setting that adds a directory to the sources of the compilation task alone. */
    private static final String EXTRA_SOURCE = "source(\"src/extra/java\")";

    /** The line of a refusal that says what to write in a build script in Kotlin. */
    private static final Pattern REMEDY = Pattern.compile("Kotlin DSL: (.+)");

    @TempDir
    Path tempDirectory;

    /**
     * Another task of the build generates sources into the same source set — the role ANTLR-, protobuf- or
     * OpenAPI-style generators play — and registers its output directory with the task that writes it. The
     * generation parses that directory too, so it runs after that task: Gradle refuses a task that reads another
     * one's output without depending on it, and a generation that ran first would parse nothing there.
     */
    @Test
    void generatesAfterAnotherTaskThatGeneratesIntoTheSourceSet() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.writeFile(Path.of("other-generator/fx/other/Helper.java"), """
                package fx.other;

                import fx.Order;
                import fx.Status;
                import fx.Transition;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** An action host another generator of the build writes. */
                public final class Helper {

                    @GraphAction
                    public ActionOutcome ship(TransitionContext<Order, Status, Transition> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        fixture.appendToBuildScript("""
                val generateOther = tasks.register<Sync>("generateOther") {
                    from("other-generator")
                    into(layout.buildDirectory.dir("generated/sources/other/main"))
                }
                sourceSets.named("main") {
                    java.srcDir(generateOther)
                }
                """);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(FixtureTask.GENERATE_OTHER.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertTrue(fixture.localExports().contains("fx.other.HelperRefs.Ship"), fixture.localExports()::toString);
        assertTrue(fixture.jarContains(new ArchiveEntry("fx/other/HelperRefs$Ship.class")));
    }

    /**
     * The generator parses what javac compiles: the source set as its include and exclude patterns filter it. A
     * draft the build excludes may not even parse, and an excluded facade must not get a vocabulary javac then
     * finds no declaration for.
     */
    @Test
    void parsesOnlyTheSourcesTheSourceSetIncludes() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(DRAFT, draft(DRAFT));
        sources.put(new TypeName("fx.legacy.OldOrders"), legacyOldOrders());
        fixture.writeSources(sources);
        fixture.appendToBuildScript("""
                sourceSets.named("main") {
                    java {
                        exclude("fx/drafts/**")
                        exclude("fx/legacy/**")
                    }
                }
                """);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        List<String> requested = requestedSources(fixture.request(MAIN));
        assertFalse(anyBelow(requested, "fx/drafts/"), requested::toString);
        assertFalse(anyBelow(requested, "fx/legacy/"), requested::toString);
        assertTrue(requested.contains("fx/Orders.java"), requested::toString);
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
        assertFalse(fixture.jarContains(new ArchiveEntry("fx/legacy/OldOrdersGraph.class")));
        assertFalse(fixture.localExports().contains("fx.legacy.OldOrders"));
    }

    /**
     * The java sources of a source set carry a filter of their own beside their patterns, the one the {@code java}
     * plugin gives its {@code **}{@code /*.java} include, and javac compiles what it selects. The generator reads the
     * source set that way too, file by file, whether the filter leaves a draft that does not parse out with a pattern
     * or with a spec, while the source set and the compilation task carry no pattern at all.
     */
    @Test
    void parsesOnlyTheSourcesTheFilterOfTheJavaSourcesSelects() throws IOException {
        for (String exclusion : List.of("\"**/Draft.java\"", "{ element -> element.file.name == \"Draft.java\" }")) {
            PluginFixture fixture = PluginFixture.basic(Files.createDirectories(
                    tempDirectory.resolve(exclusion.startsWith("{") ? "spec" : "pattern")), FIXTURE_REPOSITORY);
            Map<TypeName, String> sources = PluginFixture.domainSources();
            sources.put(DRAFT, draft(DRAFT));
            fixture.writeSources(sources);
            configureMain(fixture, "java.filter.exclude(" + exclusion + ")");

            BuildResult result = fixture.run(JAR);

            assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome(), exclusion);
            List<String> requested = requestedSources(fixture.request(MAIN));
            assertTrue(requested.contains("fx/Orders.java"), requested::toString);
            assertFalse(requested.contains("fx/drafts/Draft.java"), requested::toString);
            assertTrue(fixture.jarContains(ORDERS_GRAPH), exclusion);
        }
    }

    /**
     * A source directory that neither the source set nor its compilation task filters is still handed to the
     * generator as a directory, so a hand-written type that shares its simple name with a generated one, in a package
     * that merely ends like the generated one's, is no collision: the generator compares a generated type with the
     * original sources by the path each stands at below its source root and by the types it declares, not by how that
     * path ends.
     */
    @Test
    void aWholeSourceDirectoryStaysADirectoryOfTheRequest() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(HAND_WRITTEN_REFS, handWrittenRefs());
        fixture.writeSources(sources);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        List<String> requested = new ArrayList<>();
        for (JsonElement source : fixture.request(MAIN).getAsJsonArray(SOURCES.key())) {
            requested.add(source.getAsString());
        }
        assertEquals(1, requested.size(), requested.toString());
        assertTrue(requested.get(0).endsWith("/src/main/java"), requested.toString());
        assertTrue(fixture.jarContains(OrderNames.STATUS_CLASS));
        assertTrue(fixture.jarContains(new ArchiveEntry("legacy/fx/OrderRefs.class")));
    }

    /**
     * The generated vocabulary is a source directory set of its own, nested in the java sources of the source
     * set, so the include and exclude patterns a build gives the source set filter its original sources only: a
     * source set that includes nothing but its own package still compiles everything the generation wrote, the
     * compilation carrier included, and neither the generator nor javac reads what it leaves out.
     */
    @Test
    void compilesEverythingGeneratedWhateverTheSourceSetIncludes() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(OTHER_DRAFT, """
                package other;

                /** A draft outside the included package; it does not parse. */
                public final class Draft {

                    this is not a declaration
                }
                """);
        fixture.writeSources(sources);
        fixture.appendToBuildScript("""
                sourceSets.named("main") {
                    java { include("fx/**") }
                }
                """);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.inventoryIsSealed(MAIN));
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
        assertFalse(fixture.jarContainsGraphCompilationCarrier());
        assertTrue(fixture.localExports().contains("fx.Orders"));
        List<String> requested = requestedSources(fixture.request(MAIN));
        assertTrue(requested.contains("fx/Orders.java"), requested::toString);
        assertFalse(anyBelow(requested, "other/"), requested::toString);
    }

    /**
     * javac compiles the source set as the include and exclude patterns of the compilation task filter it too, so the
     * generator reads it that way: the task's include leaves out a draft outside it that does not parse, and its
     * excludes leave out a draft inside it and a facade, which then gets no vocabulary javac would find no
     * declaration for. The include also names the package of the compilation carrier, since it filters the
     * generated sources as well.
     */
    @Test
    void parsesOnlyTheSourcesTheCompilationTaskIncludes() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(OTHER_DRAFT, draft(OTHER_DRAFT));
        sources.put(DRAFT, draft(DRAFT));
        sources.put(LEGACY, PluginFixture.orders(LEGACY, BoundAction.APPROVE));
        fixture.writeSources(sources);
        fixture.appendToBuildScript("""
                tasks.named<JavaCompile>("compileJava") {
                    include("fx/**", "io/github/graphmaquina/generated/**")
                    exclude("fx/drafts/**", "**/Legacy.java")
                }
                """);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        List<String> requested = requestedSources(fixture.request(MAIN));
        assertTrue(requested.contains("fx/Orders.java"), requested::toString);
        assertFalse(anyBelow(requested, "other/"), requested::toString);
        assertFalse(anyBelow(requested, "fx/drafts/"), requested::toString);
        assertFalse(requested.contains("fx/Legacy.java"), requested::toString);
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
        assertFalse(fixture.jarContains(new ArchiveEntry("fx/LegacyGraph.class")));
        assertFalse(fixture.localExports().contains("fx.Legacy"), fixture.localExports()::toString);
    }

    /**
     * A filter the compilation task is given as a spec or a closure is one the generation cannot read, so the
     * generation refuses it before the generator runs, which would otherwise report the draft that filter leaves out
     * with {@code SG601}, and says to move it to the source set. The source set's own filters are followed, specs
     * included, so the build that follows that advice builds.
     */
    @Test
    void refusesAFilterOfTheCompilationTaskBeforeTheGeneratorRuns() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(DRAFT, draft(DRAFT));
        fixture.writeSources(sources);
        fixture.appendToBuildScript("""
                tasks.named<JavaCompile>("compileJava") {
                    exclude { element -> element.file.name == "Draft.java" }
                }
                """);

        BuildResult refused = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.FAILED, refused.task(GENERATE.path()).getOutcome());
        assertTrue(refused.getOutput().contains(
                "fx/drafts/Draft.java, which task ':compileJava' does not compile"), refused::getOutput);
        assertTrue(refused.getOutput().contains("When task ':compileJava' is given such a filter, give it to the java"
                + " sources of the source set instead"),
                refused::getOutput);
        assertFalse(refused.getOutput().contains("[" + DiagnosticCode.SG601 + "]"), refused::getOutput);
        assertFalse(fixture.exists(MAIN_PENDING_INVENTORY), PREPARATION_NEVER_RAN);

        fixture.replaceInBuildScript("tasks.named<JavaCompile>(\"compileJava\") {\n    exclude {",
                "sourceSets.named(\"main\") {\n    java.exclude {");

        BuildResult moved = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, moved.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.inventoryIsSealed(MAIN));
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
    }

    /**
     * A filter or a source the compilation task is given after a generation leaves that generation up to date, since
     * it changes nothing the generation reads; the preparation then refuses it, before it retires anything and before
     * javac runs: a closure that leaves a facade out of the compilation, whose vocabulary javac would compile without
     * it; a directory added to the compilation alone, whose sources the generation never read, which the refusal names
     * as the directory to give the source set; and a source put in place of the source set's, which the refusal tells
     * to give the source set instead, just as the generation itself would have told.
     */
    @Test
    void refusesAFilterOrASourceOfTheCompilationTaskBeforeThePreparation() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(LEGACY, PluginFixture.orders(LEGACY, BoundAction.APPROVE));
        fixture.writeSources(sources);
        fixture.writeFile(Path.of("src/extra/java/extra/Helper.java"), extraHelper());
        fixture.run(JAR);
        assertTrue(fixture.jarContains(new ArchiveEntry("fx/LegacyGraph.class")));
        fixture.appendToBuildScript("""
                tasks.named<JavaCompile>("compileJava") {
                    exclude { element -> element.file.name == "Legacy.java" }
                }
                """);

        BuildResult filtered = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.UP_TO_DATE, filtered.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.FAILED, filtered.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(filtered.getOutput().contains("fx/Legacy.java, which task ':compileJava' does not compile"),
                filtered::getOutput);
        assertFalse(filtered.getOutput().contains("cannot find symbol"), "javac never ran");
        assertFalse(fixture.exists(MAIN_PENDING_INVENTORY), PREPARATION_NEVER_RAN);

        fixture.replaceInBuildScript("exclude { element -> element.file.name == \"Legacy.java\" }", EXTRA_SOURCE);

        BuildResult added = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.UP_TO_DATE, added.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.FAILED, added.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(added.getOutput().contains("task ':compileJava' compiles "), added::getOutput);
        assertTrue(added.getOutput().contains(
                "extra/Helper.java, which the StateGraph generation generateStateGraphApi does not read"),
                added::getOutput);
        assertTrue(added.getOutput().contains("/src/extra/java, the directory task ':compileJava' takes that file"
                + " from, to the java sources of the source set instead, with java.srcDir(...)"), added::getOutput);
        assertFalse(fixture.exists(MAIN_PENDING_INVENTORY), PREPARATION_NEVER_RAN);

        fixture.replaceInBuildScript(EXTRA_SOURCE, "setSource(fileTree(\"src/extra/java\"))");

        BuildResult replaced = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.UP_TO_DATE, replaced.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.FAILED, replaced.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(replaced.getOutput().contains(", which task ':compileJava' does not compile."),
                replaced::getOutput);
        assertTrue(replaced.getOutput().contains("/src/extra/java, in place of its own, add the generated directory"
                + " back after them, and remove that source from task ':compileJava'"), replaced::getOutput);
        assertFalse(fixture.exists(MAIN_PENDING_INVENTORY), PREPARATION_NEVER_RAN);
    }

    /**
     * A source the compilation task is given in place of the source set's is refused before the generator runs, and
     * the refusal's fix builds as the refusal gives it: the source set takes the directories the task compiled, in
     * place of its own, the generated directory is added back after them, and the task's source goes. The legacy
     * class the replacement left out stays out. The fix also builds when the task was given no source at all, so
     * that the source set keeps no directory of its own.
     */
    @Test
    void refusesASourcePutInPlaceOfTheSourceSetsWithAFixThatBuilds() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.writeSources(Map.of(new TypeName("legacy.Old"), legacyOld()));
        for (Map.Entry<TypeName, String> source : PluginFixture.domainSources().entrySet()) {
            fixture.writeFile(Path.of("src/other/java").resolve(source.getKey().sourceFile()), source.getValue());
        }
        fixture.appendToBuildScript("""
                tasks.named<JavaCompile>("compileJava") {
                    setSource(fileTree("src/other/java"))
                }
                """);

        BuildResult refused = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.FAILED, refused.task(GENERATE.path()).getOutcome());
        assertTrue(refused.getOutput().contains("legacy/Old.java, which task ':compileJava' does not compile"),
                refused::getOutput);
        Matcher remedy = REMEDY.matcher(refused.getOutput());
        assertTrue(remedy.find(), refused::getOutput);
        assertTrue(remedy.group(1).contains("/src/other/java"), remedy.group(1));
        fixture.replaceInBuildScript("setSource(fileTree(\"src/other/java\"))", "");
        configureMain(fixture, remedy.group(1).strip());

        BuildResult fixed = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, fixed.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
        assertFalse(fixture.jarContains(new ArchiveEntry("legacy/Old.class")));
        assertTrue(fixture.inventoryIsSealed(MAIN));

        PluginFixture nothing = PluginFixture.basic(
                Files.createDirectories(tempDirectory.resolve("nothing")), FIXTURE_REPOSITORY);
        nothing.appendToBuildScript("""
                tasks.named<JavaCompile>("compileJava") {
                    setSource(files())
                }
                """);

        BuildResult refusedNothing = nothing.runFailing(JAR);

        Matcher noDirectory = REMEDY.matcher(refusedNothing.getOutput());
        assertTrue(noDirectory.find(), refusedNothing::getOutput);
        nothing.replaceInBuildScript("setSource(files())", "");
        configureMain(nothing, noDirectory.group(1).strip());

        BuildResult fixedNothing = nothing.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, fixedNothing.task(COMPILE_JAVA.path()).getOutcome());
        assertFalse(nothing.jarContains(ORDERS_GRAPH));
        assertTrue(nothing.inventoryIsSealed(MAIN));
    }

    /**
     * The generated directory is a source root the plugin adds to the source set when the source set is
     * created, so a build script that later replaces the source set's directories drops it. The compilation
     * then names that replacement, instead of javac failing on every generated type it cannot find, and the
     * remedy it prints works as printed, even for a source set whose include pattern leaves out the package of
     * the compilation carrier.
     */
    @Test
    void refusesASourceSetWhoseDirectoriesDroppedTheGeneratedRoot() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.appendToBuildScript("""
                sourceSets.named("main") {
                    java.setSrcDirs(listOf("src/main/java"))
                }
                """);

        BuildResult result = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.FAILED, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(result.getOutput().contains("does not compile"), result::getOutput);
        assertTrue(result.getOutput().contains("java.setSrcDirs"), result::getOutput);
        assertFalse(result.getOutput().contains("package OrdersGraph does not exist"), result::getOutput);

        Matcher remedy = REMEDY.matcher(result.getOutput());
        assertTrue(remedy.find(), result::getOutput);
        configureMain(fixture, "java { include(\"fx/**\") }\n    " + remedy.group(1).strip());

        BuildResult remedied = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, remedied.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
        assertTrue(fixture.inventoryIsSealed(MAIN));
    }

    /**
     * A build that keeps Gradle's default excludes leaves out of every source directory the files the Ant-style
     * default excludes name, such as the AppleDouble companion {@code ._Orders.java} a copy from macOS leaves beside
     * a source, or anything inside the directory of a version control system. The generator leaves them out too,
     * whether the source set hands it a filtered directory file by file or a whole directory to walk.
     */
    @Test
    void skipsTheFilesABuildExcludesByDefault() throws IOException {
        byte[] appleDouble = {0x00, 0x05, 0x16, 0x07, 0x00, 0x02, 0x00, 0x00, 'M', 'a', 'c', ' ', 'O', 'S', ' ', 'X',
            (byte) 0xff, (byte) 0xfe, 0x00, 0x01, '{', '}', (byte) 0x80};
        for (String filter : List.of("exclude(\"fx/drafts/**\")", "")) {
            PluginFixture fixture = PluginFixture.basic(Files.createDirectories(
                    tempDirectory.resolve(filter.isEmpty() ? "whole" : "filtered")), FIXTURE_REPOSITORY);
            fixture.writeFile(Path.of("src/main/java/fx/._Orders.java"), appleDouble);
            fixture.writeFile(Path.of("src/main/java/fx/CVS/Junk.java"), appleDouble);
            if (!filter.isEmpty()) {
                configureMain(fixture, "java { " + filter + " }");
            }

            BuildResult result = fixture.run(JAR);

            assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome(), filter);
            assertTrue(fixture.jarContains(ORDERS_GRAPH), filter);
        }
    }

    /**
     * Gradle leaves out of a source directory, with everything inside it, every directory a default exclude names,
     * the directory of a version control system, such as {@code .git}, and one named like an editor's backup or lock
     * file, such as {@code old~} or {@code .#old}, like an AppleDouble companion or like a file of a version control
     * system, such as {@code .gitignore}. javac never compiles a file inside one, and the generator, handed the source directory
     * whole, never reads one either.
     */
    @Test
    void skipsTheDirectoriesABuildExcludesByDefault() throws IOException {
        byte[] junk = {0x00, 0x05, 0x16, 0x07, 0x00, 0x02, 0x00, 0x00, 'M', 'a', 'c', ' ', 'O', 'S', ' ', 'X',
            (byte) 0xff, (byte) 0xfe, 0x00, 0x01, '{', '}', (byte) 0x80};
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        for (String directory : List.of("~", "old~", "#old#", ".#old", "%old%", "._old", ".DS_Store", ".cvsignore",
                "vssver.scc", ".gitattributes", ".gitignore", ".gitmodules", ".hgignore", ".hgsub", ".hgsubstate",
                ".hgtags", ".bzrignore", "CVS", "SCCS", ".svn", ".git", ".hg", ".bzr")) {
            fixture.writeFile(Path.of("src/main/java/fx", directory, "Junk.java"), junk);
        }

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        JsonArray requested = fixture.request(MAIN).getAsJsonArray(SOURCES.key());
        assertEquals(1, requested.size(), requested::toString);
        assertTrue(Path.of(requested.get(0).getAsString()).endsWith(Path.of("src", "main", "java")),
                requested::toString);
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
    }

    /**
     * A settings script may change the default excludes of the build, as Gradle documents, through Ant's
     * {@code DirectoryScanner}. javac never compiles a file a default exclude the build adds leaves out, and the
     * generator, which leaves out only Ant's own default excludes when it walks a whole directory, is handed the
     * files Gradle selects instead, so it never reads a draft that does not parse either.
     */
    @Test
    void leavesOutWhatADefaultExcludeOfTheBuildLeavesOut() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(DRAFT, draft(DRAFT));
        fixture.writeSources(sources);
        Path settings = fixture.projectDirectory().resolve(PluginFixture.SETTINGS_SCRIPT);
        Files.writeString(settings, Files.readString(settings)
                + "\norg.apache.tools.ant.DirectoryScanner.addDefaultExclude(\"**/Draft.java\")\n");

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        List<String> requested = requestedSources(fixture.request(MAIN));
        assertTrue(requested.contains("fx/Orders.java"), requested::toString);
        assertFalse(requested.contains("fx/drafts/Draft.java"), requested::toString);
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
    }

    /**
     * A source set filtered by a pattern hands the generator its files one by one. A hand-written type that only
     * shares the file name of a generated source, in a package that merely ends like the generated one's, is no
     * collision there either: a listed file stands where its package declaration puts it.
     */
    @Test
    void aHandWrittenTypeNamedLikeAGeneratedOneIsNoCollisionInAFilteredSourceSet() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(HAND_WRITTEN_REFS, handWrittenRefs());
        fixture.writeSources(sources);
        fixture.appendToBuildScript("""
                sourceSets.named("main") {
                    java { exclude("fx/drafts/**") }
                }
                """);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        List<String> requested = requestedSources(fixture.request(MAIN));
        assertTrue(requested.contains("legacy/fx/OrderRefs.java"), requested::toString);
        assertTrue(fixture.jarContains(OrderNames.STATUS_CLASS));
        assertTrue(fixture.jarContains(new ArchiveEntry("legacy/fx/OrderRefs.class")));
    }

    /**
     * A source or a pattern set on the compile task itself filters the generated sources too, and no line added
     * to the source set can undo that, so the refusal also says to remove that setting from the task.
     */
    @Test
    void refusesACompilationTaskThatFiltersOutTheGeneratedSourcesAndSaysToRemoveThatFilter() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.appendToBuildScript("""
                tasks.named<JavaCompile>("compileJava") {
                    exclude("io/github/graphmaquina/generated/**")
                }
                """);

        BuildResult result = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.FAILED, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(result.getOutput().contains("does not compile"), result::getOutput);
        assertTrue(result.getOutput().contains("remove that setting from task ':compileJava'"), result::getOutput);
    }

    /** Adds {@code configuration}, in Kotlin DSL, to what the build script says of the main source set. */
    private static void configureMain(PluginFixture fixture, String configuration) throws IOException {
        fixture.appendToBuildScript("sourceSets.named(\"main\") {\n    " + configuration + "\n}\n");
    }

    /** Whether a path of {@code requested} starts with {@code directory}. */
    private static boolean anyBelow(List<String> requested, String directory) {
        return requested.stream().anyMatch((String source) -> source.startsWith(directory));
    }

    /** The source of {@code fx.legacy.OldOrders}, a machine of the legacy package that the source set leaves out. */
    private static String legacyOldOrders() {
        return """
                package fx.legacy;

                import fx.ActionsRefs;
                import fx.Order;
                import fx.OrderRefs;
                import fx.OrderRefusal;
                import fx.Status;
                import fx.Transition;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fx.Status.DONE;
                import static fx.Status.NEW;
                import static fx.Transition.APPROVE;

                /** A machine the build leaves out. */
                @GenerateGraphApi(reasons = OrderRefusal.class)
                @OldOrdersGraph.Definition(initial = NEW, terminals = DONE,
                    state = OrderRefs.Status.class, id = OrderRefs.Id.class)
                @OldOrdersGraph.StatePolicy(state = NEW, otherwise = OrderRefusal.APPROVE_FIRST)
                public interface OldOrders extends Machine<Order, Status, Transition> {

                    @OldOrdersGraph.Transition(id = APPROVE, from = NEW, to = DONE, action = ActionsRefs.Approve.class)
                    Outcome<Order, Status, Transition> approve(Order order);
                }
                """;
    }

    /** The source of {@code extra.Helper}, a class that only the compilation task is given. */
    private static String extraHelper() {
        return """
                package extra;

                /** A class only the compilation task is given. */
                public final class Helper {

                    private Helper() {
                    }
                }
                """;
    }

    /** The source of {@code legacy.Old}, a class that only the source set holds. */
    private static String legacyOld() {
        return """
                package legacy;

                /** A class only the source set holds. */
                public final class Old {

                    private Old() {
                    }
                }
                """;
    }

    /** The source of {@link #HAND_WRITTEN_REFS}. */
    private static String handWrittenRefs() {
        return """
                package legacy.fx;

                /** A hand-written type named like the generated fx.OrderRefs, in another package. */
                public final class OrderRefs {

                    private OrderRefs() {
                    }
                }
                """;
    }

    /**
     * The source of {@code type}, a class named {@code Draft} that does not parse, so the generator fails with
     * {@code SG601} if it reads it.
     */
    private static String draft(TypeName type) {
        return """
                package %s;

                /** A draft the build leaves out; it does not parse. */
                public final class Draft {

                    this is not a declaration
                }
                """.formatted(type.packageName());
    }

    /**
     * The sources a request lists, each relative to the {@code src/main/java} root it lies under; a source that
     * lies under no such root fails the calling test.
     *
     * @param request the parsed request
     * @return the relative paths, sorted
     */
    private static List<String> requestedSources(JsonObject request) {
        String root = "/src/main/java/";
        List<String> requested = new ArrayList<>();
        for (JsonElement source : request.getAsJsonArray(SOURCES.key())) {
            String path = source.getAsString();
            int index = path.indexOf(root);
            assertTrue(index >= 0, path);
            requested.add(path.substring(index + root.length()));
        }
        requested.sort(String::compareTo);
        return requested;
    }
}
