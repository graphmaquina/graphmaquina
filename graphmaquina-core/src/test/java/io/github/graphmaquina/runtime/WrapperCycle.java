package io.github.graphmaquina.runtime;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.concurrent.CompletionException;

/** Makes the wrappers whose chain of causes never ends. */
final class WrapperCycle {

    private WrapperCycle() { }

    /**
     * Two CompletionExceptions, each the cause of the other; this is the outer one. No public constructor leaves the
     * cause unset for initCause to close the loop later, and a subclass is not the exact class the engine unwraps, so
     * the pair is written with the inner one's cause replaced by the outer one and read back: the stream refers to the
     * outer one again, which closes the loop.
     */
    static CompletionException pair() throws IOException, ClassNotFoundException {
        RuntimeException placeholder = new RuntimeException("stands for the outer wrapper");
        CompletionException outer = new CompletionException("outer", new CompletionException("inner", placeholder));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes) {
            {
                enableReplaceObject(true);
            }

            @Override
            protected Object replaceObject(Object written) {
                return written == placeholder ? outer : written;
            }
        }) {
            out.writeObject(outer);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (CompletionException) in.readObject();
        }
    }
}
