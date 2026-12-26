package io.github.graphmaquina.gradle;

import lombok.NonNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** The version the plugin was built at, which is also the default version of the generator it runs. */
record PluginVersion(@NonNull String value) {

    /**
     * The version of this plugin. It is read from a filtered resource rather than from the jar manifest: TestKit's
     * {@code withPluginClasspath()} loads the plugin from {@code build/classes/java/main} and
     * {@code build/resources/main}, so {@code Package.getImplementationVersion()} returns {@code null} there while the
     * resource is present in both a jar and a classes directory.
     */
    static PluginVersion own() {
        // The resource processResources filters this plugin's own version into.
        String resource = "version.properties";
        Properties properties = new Properties();
        try (InputStream stream = PluginVersion.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException(resource + " is missing from the plugin classpath");
            }
            properties.load(stream);
        } catch (IOException cause) {
            throw new IllegalStateException("Cannot read " + resource, cause);
        }
        String version = properties.getProperty("version");
        if (version == null || version.isBlank()) {
            throw new IllegalStateException(resource + " declares no version");
        }
        return new PluginVersion(version);
    }

    @Override
    public String toString() {
        return value;
    }
}
