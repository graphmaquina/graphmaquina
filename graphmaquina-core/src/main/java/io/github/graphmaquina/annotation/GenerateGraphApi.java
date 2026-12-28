package io.github.graphmaquina.annotation;

import io.github.graphmaquina.api.RejectionReason;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a {@code Machine<E, S, T>} interface for typed graph API generation and names the enum of its rejection
 * reasons, which types the reason of every policy and every rejection its generated vocabulary declares.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface GenerateGraphApi {

    /**
     * The enum of the reasons this machine refuses a request for: one of its own, or one that several machines share.
     *
     * @return the enum, which the package of the machine must be able to access
     */
    Class<? extends RejectionReason> reasons();
}
