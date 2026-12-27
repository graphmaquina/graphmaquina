package io.github.graphmaquina.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins {@link ProcessorPath} to the way the processor class loader of javac searches a processor path: directories,
 * jars, the {@code Class-Path} of a jar's manifest, and the versioned entries of a multi-release jar for the release
 * of the JVM javac runs in, whatever JVM these tests run in.
 */
class ProcessorPathTest {

    /** The class file every path here looks for. */
    static final ResourceName FILE = new ResourceName("p/Probe.class");

    /** The class file of a jar that does not hold {@link #FILE}. */
    private static final ResourceName OTHER = new ResourceName("q/Other.class");

    /** A jar that holds {@link #OTHER} and not {@link #FILE}. */
    private static final Path OTHER_JAR = Path.of("other.jar");

    /** What every class file here holds, which nothing reads. */
    private static final byte[] CONTENT = "class".getBytes(StandardCharsets.UTF_8);

    @Test
    void aDirectoryOrAJarThatHoldsTheFileReachesIt(@TempDir Path directory) throws IOException {
        Path classes = directory.resolve("classes");
        classFile(classes, FILE);
        Path holding = holdingJar(directory);
        Path other = otherJar(directory);
        Path text = directory.resolve("notes.txt");
        Files.writeString(text, "no archive", StandardCharsets.UTF_8);

        assertTrue(ProcessorPath.reaches(List.of(classes), FILE, 21));
        assertTrue(ProcessorPath.reaches(List.of(other, holding), FILE, 21));
        assertFalse(ProcessorPath.reaches(List.of(other, text, directory.resolve("absent.jar")), FILE, 21));
    }

    /**
     * A jar reaches what the {@code Class-Path} of its manifest names, relative to the jar or as a file URL, and the
     * search ends when two manifests name each other.
     */
    @Test
    void aJarReachesWhatTheClassPathOfItsManifestNames(@TempDir Path directory) throws IOException {
        Path holding = holdingJar(Files.createDirectories(directory.resolve(ProcessorJars.LIB)));
        Path relative = jar(directory.resolve("relative.jar"), classPath("lib/holding.jar"));
        Path absolute = jar(directory.resolve("absolute.jar"), classPath(holding.toUri().toString()));
        Path one = directory.resolve("one.jar");
        Path two = directory.resolve("two.jar");
        jar(one, classPath(two.getFileName().toString()));
        jar(two, classPath(one.getFileName().toString()));

        assertTrue(ProcessorPath.reaches(List.of(relative), FILE, 21));
        assertTrue(ProcessorPath.reaches(List.of(absolute), FILE, 21));
        assertFalse(ProcessorPath.reaches(List.of(one), FILE, 21));
    }

    /**
     * A multi-release jar that holds the file only for Java 22 reaches it for javac of Java 22 and later, and not for
     * javac of Java 21, whichever JVM searches it. A directory laid out the same way is no multi-release jar and
     * reaches it for no release.
     */
    @Test
    void aMultiReleaseJarReachesItsVersionedEntriesForTheReleaseOfJavac(@TempDir Path directory) throws IOException {
        Path versioned = versionedJar(directory, 22);
        Path exploded = directory.resolve("exploded");
        classFile(exploded, ProcessorJars.versioned(22, FILE));

        assertFalse(ProcessorPath.reaches(List.of(versioned), FILE, 21));
        assertTrue(ProcessorPath.reaches(List.of(versioned), FILE, 22));
        assertTrue(ProcessorPath.reaches(List.of(versioned), FILE, 25));
        assertFalse(ProcessorPath.reaches(List.of(exploded), FILE, 25));
    }

    /**
     * A {@code Class-Path} name that holds a character a URI does not allow, such as {@code [}, {@code {} or
     * {@code ^}, names a jar the processor class loader of javac reaches, since that loader resolves the name against
     * the jar as a URL.
     */
    @Test
    void aClassPathNameThatIsNoUriReachesTheJarItNames(@TempDir Path directory) throws IOException {
        Path lib = Files.createDirectories(directory.resolve(ProcessorJars.LIB));
        for (String name : List.of("proc[1].jar", "proc{x}.jar", "proc^x.jar")) {
            jar(lib.resolve(name), new Manifest(), FILE);
            Path pathing = jar(directory.resolve("pathing to " + name.charAt(4) + MavenFixture.JAR_SUFFIX),
                    classPath("lib/" + name));

            assertTrue(ProcessorPath.reaches(List.of(pathing), FILE, 21), name);
        }
    }

    /**
     * Where the release of javac's JDK is unknown, a multi-release jar reaches the file under any of its versioned
     * entries, whichever JVM searches it: the check refuses no path javac might take.
     */
    @Test
    void anUnknownReleaseReadsEveryVersionedEntry(@TempDir Path directory) throws IOException {
        Path versioned = versionedJar(directory, 99);
        Path other = jar(directory.resolve(OTHER_JAR), multiRelease(), ProcessorJars.versioned(99, OTHER));

        assertTrue(ProcessorPath.reaches(List.of(versioned), FILE, 0));
        assertFalse(ProcessorPath.reaches(List.of(other), FILE, 0));
    }

    /**
     * A release far beyond any JDK, as a damaged {@code release} file may declare, is read like any other, without
     * a lookup for each release below it.
     */
    @Test
    void anAbsurdReleaseIsReadWithoutALookupForEachReleaseBelowIt(@TempDir Path directory) throws IOException {
        Path versioned = versionedJar(directory, 22);

        assertTrue(assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> ProcessorPath.reaches(List.of(versioned), FILE, 20_260_101)));
    }

    /** The URL of an entry of such a jar holds {@code !/} twice, once in the path of the jar. */
    @Test
    void aJarWithoutTheFileBelowADirectoryNamedWithAnExclamationMarkDoesNotReachIt(@TempDir Path directory)
            throws IOException {
        Path below = Files.createDirectories(directory.resolve("wow!"));
        Path other = otherJar(below);

        assertFalse(ProcessorPath.reaches(List.of(other), FILE, 21));
    }

    /**
     * A search leaves no jar open, so a jar written again is read again. The JVM shares the contents of an open jar
     * among all its readers for as long as the time of the file stays the same, which this test makes sure of.
     */
    @Test
    void aJarWrittenAgainAfterASearchIsReadAgain(@TempDir Path directory) throws IOException {
        FileTime written = FileTime.fromMillis(1_700_000_000_000L);
        Path jar = jar(directory.resolve(ProcessorJars.PROCESSOR), new Manifest(), OTHER);
        Files.setLastModifiedTime(jar, written);
        assertFalse(ProcessorPath.reaches(List.of(jar), FILE, 21));

        jar(jar, new Manifest(), FILE);
        Files.setLastModifiedTime(jar, written);
        assertTrue(ProcessorPath.reaches(List.of(jar), FILE, 21));
    }

    /**
     * The class loader of Java 21 throws on such a name and the one of Java 25 skips it, so nothing is known of a path
     * that holds one: it is not refused, and javac says what it makes of it.
     */
    @Test
    void aClassPathNameWithAMalformedEscapeRefusesNothing(@TempDir Path directory) throws IOException {
        jar(directory.resolve(ProcessorJars.PROCESSOR), new Manifest(), FILE);
        Path pathing = jar(directory.resolve(ProcessorJars.PATHING), classPath("%zz.jar processor.jar"), OTHER);

        assertTrue(ProcessorPath.reaches(List.of(pathing), FILE, 21));
    }

    /** A manifest whose {@code Class-Path} is {@code value}. */
    private static Manifest classPath(String value) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, value);
        return manifest;
    }

    /** The manifest of a multi-release jar. */
    private static Manifest multiRelease() {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MULTI_RELEASE, "true");
        return manifest;
    }

    /** Writes, in {@code directory}, a multi-release jar that holds {@link #FILE} only from {@code release} on. */
    private static Path versionedJar(Path directory, int release) throws IOException {
        return jar(directory.resolve("versioned.jar"), multiRelease(), ProcessorJars.versioned(release, FILE));
    }

    /** Writes, in {@code directory}, a jar that holds nothing but {@link #FILE}. */
    private static Path holdingJar(Path directory) throws IOException {
        return jar(directory.resolve("holding.jar"), new Manifest(), FILE);
    }

    /** Writes, in {@code directory}, a jar that holds nothing but {@link #OTHER}. */
    private static Path otherJar(Path directory) throws IOException {
        return jar(directory.resolve(OTHER_JAR), new Manifest(), OTHER);
    }

    /** Writes {@code file} below the directory {@code root}. */
    private static void classFile(Path root, ResourceName file) throws IOException {
        Path written = root.resolve(file.value());
        Files.createDirectories(written.getParent());
        Files.write(written, CONTENT);
    }

    /** Writes a jar at {@code jar} with {@code manifest} and an entry for each of {@code entries}. */
    private static Path jar(Path jar, Manifest manifest, ResourceName... entries) throws IOException {
        manifest.getMainAttributes().putIfAbsent(Attributes.Name.MANIFEST_VERSION, ProcessorJars.MANIFEST_VERSION);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            for (ResourceName entry : entries) {
                out.putNextEntry(new JarEntry(entry.value()));
                out.write(CONTENT);
                out.closeEntry();
            }
        }
        return jar;
    }
}
