package io.github.graphmaquina.test;

import io.github.graphmaquina.error.CascadeException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.test.internal.Checks;
import java.util.List;

/**
 * Chainable assertion over a {@link CascadeException}, the aggregate a COLLECT cascade raises after trying
 * every element. The elements that failed are kept in the order they were tried and are read one at a time
 * through {@link #error(int)}; the journal, which {@link #journal()} reads, is the parent call's: every
 * action that ran, the collected elements' included, not any single element's.
 */
public final class CascadeAbortAssert extends BaseCallFailureAssert<CascadeAbortAssert> {

    private final CascadeException cascade;

    CascadeAbortAssert(ViewContext context, CascadeException cascade) {
        super(context, cascade);
        this.cascade = cascade;
    }

    @Override
    protected CascadeAbortAssert self() {
        return this;
    }

    public CascadeAbortAssert hasErrorCount(int expected) {
        Checks.equal(context, FixedProperty.ERROR_COUNT, expected, cascade.errors().size());
        return this;
    }

    /** One collected element, by its position among the failures rather than among the cascaded entities. */
    public AbortAssert error(int index) {
        return new AbortAssert(context.at(index), Checks.elementAt(context, cascade.errors(), index));
    }
}
