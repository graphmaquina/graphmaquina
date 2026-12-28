package io.github.graphmaquina.api;

/**
 * What a guard knew when it refused, with the constant it refused for. A record of the values is the natural
 * implementation: the outcome, the flow and the logs read it after the guard ended.
 *
 * @param <R> the enum of the reasons
 */
public interface RejectionDetail<R extends Enum<R> & RejectionReason> {

    /** The constant the guard refused for, never null and the same each time. */
    R reason();

    /**
     * The refusal in words, which is printed in place of the constant's: the text of the constant, unless the detail
     * words it with its values. It answers as {@link RejectionReason#text()} must.
     */
    default String text() {
        return reason().text();
    }
}
