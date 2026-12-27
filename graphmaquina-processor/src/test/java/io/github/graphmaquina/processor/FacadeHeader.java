package io.github.graphmaquina.processor;

/**
 * The annotations a fixture writes over the declaration of a facade, as whole lines of source. It is a type apart from
 * {@link FacadeMembers}, so that a call that swaps the two does not compile.
 */
record FacadeHeader(String source) {

    /** The header with {@code moreSource}, whole lines too, after its own. */
    FacadeHeader with(String moreSource) {
        return new FacadeHeader(source + moreSource);
    }

    /** The header with {@code replacement} wherever it spells {@code target}. */
    FacadeHeader replace(String target, String replacement) {
        return new FacadeHeader(source.replace(target, replacement));
    }

    /** The lines themselves, as the source of a facade takes them. */
    @Override
    public String toString() {
        return source;
    }
}
