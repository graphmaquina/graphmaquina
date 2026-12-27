package io.github.graphmaquina.maven;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

/**
 * A processor path, searched for one class file as the processor class loader of javac searches it. That loader is a
 * {@link URLClassLoader} over the entries of the path, which runs in the JVM javac runs in and reads a multi-release
 * jar for the release of that JVM. A loader made here would read such a jar for the release of the JVM running Maven
 * instead, so this search reads it for a release it is given.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class ProcessorPath {

    /**
     * The release read where the release of javac's JDK is unknown: above every release, so no versioned entry is
     * left out.
     */
    private static final Runtime.Version ABOVE_EVERY_RELEASE =
        Runtime.Version.parse(Integer.toString(Integer.MAX_VALUE));

    /**
     * Whether {@code entries} reach {@code file} for the release {@code feature}. A {@link URLClassLoader} over the
     * entries, in their order, reaches what the processor class loader of javac reaches: the entries, and the jars
     * and directories the {@code Class-Path} of a jar's manifest names, resolved against the URL of that jar. A
     * directory it reaches holds the file when the file is below it. A jar holds the file when reading it for that
     * release, as a multi-release jar when its manifest declares it one, finds the file. The jars read are those in
     * which the loader finds the file under its own name, as it does in every jar that holds the file outside
     * {@code META-INF/versions/}, and those in which it finds {@code META-INF/MANIFEST.MF}, under which name the
     * {@code jar} tool writes the manifest a multi-release jar needs. A jar that cannot be opened holds nothing. A
     * jar that the loader reaches but does not name, as one a {@code Class-Path} names with a {@code #} after it, holds
     * the file when the loader finds it there.
     *
     * <p>The loader of Java 21 cannot search a path on which a {@code Class-Path} holds a malformed {@code %} escape,
     * and the one of Java 25 leaves that name out. Nothing is known of such a path here, so it is taken to reach the
     * file, and javac says what it makes of it.</p>
     *
     * <p>Where the release is unknown, a multi-release jar is read for a release above every release, so it holds
     * the file under any of its versioned entries: the check then refuses no path that a javac of some release could
     * take, and a javac of an older release may still fail on it later.</p>
     *
     * @param entries the entries of the path, in their order, each resolved where javac runs
     * @param file the class file, as its path below an entry, such as {@code p/Probe.class}
     * @param feature the feature release of the JDK that javac belongs to, {@code 0} when it is unknown
     * @return {@code true} if a directory or a jar the path reaches holds the file for that release
     */
    static boolean reaches(List<Path> entries, ResourceName file, int feature) {
        Runtime.Version release = feature > 0 ? Runtime.Version.parse(Integer.toString(feature)) : ABOVE_EVERY_RELEASE;
        List<URL> urls = new ArrayList<>();
        for (Path entry : entries) {
            try {
                urls.add(entry.toUri().toURL());
            } catch (MalformedURLException unusable) {
                // javac leaves out an entry it cannot name.
            }
        }
        URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), null);
        try {
            for (ResourceName name : List.of(file, new ResourceName(JarFile.MANIFEST_NAME))) {
                Enumeration<URL> found = loader.findResources(name.value());
                while (found.hasMoreElements()) {
                    URL resource = found.nextElement();
                    Optional<File> jar = jarOf(resource);
                    if (jar.isPresent() ? holds(jar.get(), file, release) : name.equals(file)) {
                        return true;
                    }
                }
            }
            return false;
        } catch (IOException unreadable) {
            // findResources declares this failure; its implementations in Java 21 and 25 never throw it.
            return false;
        } catch (IllegalArgumentException malformedEscape) {
            return true;
        } finally {
            try {
                loader.close();
            } catch (IOException unclosable) {
                // The lookup has answered; a jar the loader could not close is left to the JVM.
            }
        }
    }

    /**
     * Whether {@code jar} holds {@code file} for {@code release}, read as a multi-release jar when its manifest
     * declares it one. A jar that cannot be opened holds nothing.
     */
    private static boolean holds(File jar, ResourceName file, Runtime.Version release) {
        try (JarFile read = new JarFile(jar, true, ZipFile.OPEN_READ, release)) {
            return read.getJarEntry(file.value()) != null;
        } catch (IOException unreadable) {
            return false;
        }
    }

    /**
     * The jar {@code resource} is an entry of, empty for a file of a directory and for an entry whose URL names no jar
     * file. The loader resolves a name the {@code Class-Path} of a manifest gives against the URL of that jar as a URL,
     * which keeps the name as the manifest spells it, so it may hold a character a URI does not allow, such as
     * {@code [}, <code>&#123;</code> or {@code ^}, or one that has a meaning in it, such as {@code ?}. The loader then
     * opens the file its URL names, on this machine when the host is {@code localhost}, with the {@code %} escapes
     * decoded, and so does this. The path of the jar may hold {@code !/} too, so its end is the last one.
     */
    private static Optional<File> jarOf(URL resource) {
        String entry = resource.getFile();
        int end = entry.lastIndexOf("!/");
        if (!UrlPrefix.JAR.opens(resource.toExternalForm()) || end < 0 || !UrlPrefix.FILE.opens(entry)) {
            return Optional.empty();
        }
        String path = UrlPrefix.FILE.remainingText(entry.substring(0, end));
        if (UrlPrefix.LOCAL_HOST.opens(path)) {
            path = UrlPrefix.LOCAL_HOST.remainingText(path);
        }
        return Optional.of(new File(URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8)));
    }

    /** What the URL of an entry of a jar, or a part of it, starts with. */
    @RequiredArgsConstructor
    private enum UrlPrefix {

        /** The scheme of the URL of an entry of a jar. */
        JAR("jar:", false),

        /** The scheme of the URL of a file. */
        FILE("file:", false),

        /** What follows the scheme in the URL of a file that names this machine, in capitals or not. */
        LOCAL_HOST("//localhost", true);

        private final String prefix;
        private final boolean inAnyCase;

        boolean opens(String urlText) {
            return urlText.regionMatches(inAnyCase, 0, prefix, 0, prefix.length());
        }

        /** {@code urlText}, which this prefix opens, without it. */
        String remainingText(String urlText) {
            return urlText.substring(prefix.length());
        }
    }
}
