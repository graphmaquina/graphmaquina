package consumer;

import io.github.graphmaquina.api.RejectionDetail;
import java.util.Locale;

/** {@link Reason#NOT_READY} with the hour at which the subject will be ready. */
record ReadyAt(Hour hour) implements RejectionDetail<Reason> {

    /** The hours that the tests tell apart. */
    enum Hour { NOON, DUSK }

    @Override
    public Reason reason() { return Reason.NOT_READY; }

    @Override
    public String text() { return "ready at " + hour.name().toLowerCase(Locale.ROOT); }
}
