package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import org.gradle.jvm.toolchain.JavaInstallationMetadata;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaLauncher;

/**
 * The launcher of an installation of Java {@code release} in {@code home}, a directory without one, and what Gradle
 * knows of that installation: its release and its directory. Nothing asks for the rest, which throws.
 */
@RequiredArgsConstructor
final class EmptyInstallation implements JavaLauncher, JavaInstallationMetadata {

    private final JavaLanguageVersion release;
    private final Directory home;

    private static UnsupportedOperationException neverAsked() {
        return new UnsupportedOperationException("nothing asks this of the installation");
    }

    @Override
    public JavaInstallationMetadata getMetadata() { return this; }

    @Override
    public JavaLanguageVersion getLanguageVersion() { return release; }

    @Override
    public Directory getInstallationPath() { return home; }

    @Override
    public RegularFile getExecutablePath() { throw neverAsked(); }

    @Override
    public String getJavaRuntimeVersion() { throw neverAsked(); }

    @Override
    public String getJvmVersion() { throw neverAsked(); }

    @Override
    public String getVendor() { throw neverAsked(); }

    @Override
    public boolean isCurrentJvm() { throw neverAsked(); }
}
