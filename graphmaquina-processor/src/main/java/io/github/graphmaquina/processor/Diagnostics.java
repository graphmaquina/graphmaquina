package io.github.graphmaquina.processor;

import com.sun.source.util.Trees;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.Optional;
import java.util.OptionalLong;
import javax.annotation.processing.Messager;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.tools.Diagnostic;
import lombok.AccessLevel;
import lombok.Getter;

/**
 * Reports and counts javac errors as "[SGnnn] message". Explicit annotation values use verified source expressions,
 * including nested repeatables; defaults and declarations without source retain Messager's available anchor.
 * The source expressions come from javac's {@code Trees}, which only a plain javac processing environment provides.
 * The fallback covers a processing environment that {@code Trees} refuses (IllegalArgumentException) and a runtime
 * on which the {@code Trees} class itself cannot be loaded (NoClassDefFoundError, as without the jdk.compiler
 * module). The first case is any environment that is not javac's own, such as a wrapped one or ECJ. In either case,
 * no source is available: every diagnostic is reported through {@code Messager} with the element, annotation and
 * value anchors, as for a declaration without source.
 */
final class Diagnostics {

    private final Messager messager;
    private final Trees trees;
    private final AnnotationSources sources;
    @Getter(AccessLevel.PACKAGE)
    private int errors;
    private boolean muted;

    Diagnostics(ProcessingEnvironment environment) {
        messager = environment.getMessager();
        trees = treesOf(environment);
        sources = new AnnotationSources(trees);
    }

    /**
     * The trees of a plain javac environment; null when the environment is not one, or when the processor's class
     * loader cannot load {@code Trees} even in a javac environment, so that there is no source to offer.
     */
    private static Trees treesOf(ProcessingEnvironment environment) {
        try {
            return Trees.instance(environment);
        } catch (IllegalArgumentException | NoClassDefFoundError unsupported) {
            return null;
        }
    }

    /** Source start of an explicitly written value, shared by diagnostic emission and occurrence ordering. */
    OptionalLong sourceStart(DiagnosticAnchor anchor) {
        if (anchor.annotation().isEmpty() || anchor.value().isEmpty()) {
            return OptionalLong.empty();
        }
        Optional<AnnotationSources.Location> location = sources.find(anchor.element(), anchor.annotation().get(),
                anchor.value().get());
        return location.isPresent() ? OptionalLong.of(location.get().start()) : OptionalLong.empty();
    }

    /**
     * Reports and counts nothing from here on. For a compilation that javac refuses over a type it could not resolve,
     * where what this processor would say may rest on that type.
     */
    void mute() {
        muted = true;
    }

    /** Does {@code work}, with nothing it finds reported or counted. */
    void quietly(Runnable work) {
        boolean before = muted;
        muted = true;
        try {
            work.run();
        } finally {
            muted = before;
        }
    }

    /** {@code message} as javac prints it, after the code it is reported with. */
    private static String describe(DiagnosticCode code, String message) {
        return "[" + code.name() + "] " + message;
    }

    /** Reported without an anchor, for a failure of the compilation itself rather than of a declaration. */
    void error(DiagnosticCode code, String message) {
        if (muted) {
            return;
        }
        errors++;
        messager.printMessage(Diagnostic.Kind.ERROR, describe(code, message));
    }

    void error(DiagnosticCode code, String message, Element element) {
        if (muted) {
            return;
        }
        errors++;
        messager.printMessage(Diagnostic.Kind.ERROR, describe(code, message), element);
    }

    void error(DiagnosticCode code, String message, Element element, AnnotationMirror mirror) {
        if (muted) {
            return;
        }
        errors++;
        messager.printMessage(Diagnostic.Kind.ERROR, describe(code, message), element, mirror);
    }

    /** Reports once at the exact expression when bound, otherwise at Messager's best available anchor. */
    void error(DiagnosticCode code, String message, Element element, AnnotationMirror mirror, AnnotationValue value) {
        if (muted) {
            return;
        }
        errors++;
        String formatted = describe(code, message);
        Optional<AnnotationSources.Location> location = sources.find(element, mirror, value);
        if (location.isPresent()) {
            AnnotationSources.Location source = location.get();
            trees.printMessage(Diagnostic.Kind.ERROR, formatted, source.tree(), source.unit());
        } else {
            messager.printMessage(Diagnostic.Kind.ERROR, formatted, element, mirror, value);
        }
    }
}
