package io.github.graphmaquina.processor;

/**
 * The members a fixture writes in the body of a facade, as whole lines of source. It is a type apart from
 * {@link FacadeHeader}, so that a call that swaps the two does not compile.
 */
record FacadeMembers(String source) {

    /** The members with {@code moreSource}, whole lines too, after them. */
    FacadeMembers with(String moreSource) {
        return new FacadeMembers(source + moreSource);
    }

    /** The members with {@code replacement} wherever they spell {@code target}. */
    FacadeMembers replace(String target, String replacement) {
        return new FacadeMembers(source.replace(target, replacement));
    }

    /** The lines themselves, as the source of a facade takes them. */
    @Override
    public String toString() {
        return source;
    }
}
