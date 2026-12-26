import io.github.graphmaquina.api.FailureKind;

/** Holds a failure kind of no package, which a drawing shows by its whole binary name. */
public final class Unpackaged {

    private Unpackaged() { }

    /** The kind. */
    public record Second() implements FailureKind { }
}
