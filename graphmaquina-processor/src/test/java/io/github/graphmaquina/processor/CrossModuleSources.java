package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.nio.file.Path;
import java.util.Map;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The two reference scenarios of composing machines across modules, kept once as real sources: the producer publishes
 * the payments and the items, and knows neither bookings nor orders; the consumer binds a payment as the sub-machine
 * of a booking's {@code DEPOSIT}, watches the items of a paid order, and builds a set of the four machines. The build
 * names their directory, {@link BuildDirectory#CROSS_MODULE}, whose {@code producer} and {@code consumer}
 * subdirectories are package roots, and the guide on composing machines across modules quotes them.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class CrossModuleSources {

    /** The producer's sources: the packages {@code pay} and {@code stock}. */
    static Map<TypeName, String> producer() {
        return FixtureSources.read(root().resolve("producer"));
    }

    /** The consumer's sources: the packages {@code book}, {@code shop} and {@code app}. */
    static Map<TypeName, String> consumer() {
        return FixtureSources.read(root().resolve("consumer"));
    }

    /** The directory that holds both sides, beside the package roots of the loans, which the build plugins' tests run. */
    private static Path root() {
        return BuildDirectory.CROSS_MODULE.path();
    }
}
