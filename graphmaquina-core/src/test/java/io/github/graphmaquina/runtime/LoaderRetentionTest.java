package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocParts.NOTIFY_HOOK;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.runtime.GarbageCollection.assumeCollectingJvm;
import static io.github.graphmaquina.runtime.GarbageCollection.collected;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.WatchCondition;
import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * What closing a registry leaves on the thread that closes it: nothing that keeps the library's classes reachable, so
 * that an application server can unload the library with the application while the thread that closed the registry, a
 * thread of the server's own, lives on. The library and the graph are loaded by a class loader of their own, a thread
 * builds a registry with a default executor there and closes it, then waits until the loader has been checked, and
 * that loader must be collectable meanwhile. The registry runs no call: a call compares records, TransitionKey's equals
 * for one, and the JDK keeps the method handle that such a comparison adapts to the record in a soft cache, which
 * System.gc() need not clear. The test assumes a JVM that collects on System.gc().
 */
class LoaderRetentionTest {

    /**
     * Builds a registry of the doc machine, with a callback of every kind and the default executor, and closes it. The
     * names of its two guards share a hash code, so building the graph compares them with {@code equals}.
     */
    public static final class BuildAndClose implements Runnable {

        @Override
        public void run() {
            GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                    .transition(SUBMIT, DRAFT, REVIEW)
                        .guard(new GuardName("Aa"),
                                (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.pass())
                        .guard(new GuardName("BB"),
                                (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.pass())
                        .action(CallbackNames.SUBMIT,
                                (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                        .afterCommit(NOTIFY_HOOK, (Doc doc) -> { }).endTransition()
                    .transition(DISCARD, DRAFT, ARCHIVED).endTransition()
                    .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                    .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                    .watch(PUBLISHED, DOCS, (Doc doc) -> List.of(), (Doc peer) -> Optional.empty())
                        .when(WatchCondition.allIn(ARCHIVED)).execute(ARCHIVE)
                        .when(new ConditionName("abandoned"), (Doc doc, Collection<? extends Doc> peers,
                                           PeerView<Doc, DocStatus, DocTransition> view) -> false)
                            .execute(ARCHIVE).endWatch()
                    .build();
            MachineRegistry.builder()
                    .add(StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id))
                    .build().close();
        }
    }

    /**
     * Loads {@link BuildAndClose} with a class loader of its own, over the library's classes and the tests', hands it
     * to {@code closer} through {@code task} and starts {@code closer}, which runs it and counts {@code closed} down.
     * The caller keeps only the returned weak reference to that loader.
     */
    private static WeakReference<ClassLoader> runInALoaderOfItsOwn(AtomicReference<Runnable> task, Thread closer,
                                                                   CountDownLatch closed) throws Exception {
        URL[] classes = {MachineRegistry.class.getProtectionDomain().getCodeSource().getLocation(),
                Doc.class.getProtectionDomain().getCodeSource().getLocation()};
        try (URLClassLoader loader = new URLClassLoader(classes, ClassLoader.getPlatformClassLoader())) {
            task.set((Runnable) loader.loadClass(BuildAndClose.class.getName()).getConstructor().newInstance());
            closer.start();
            assertTrue(closed.await(10, TimeUnit.SECONDS), "the registry was not built and closed");
            return new WeakReference<>(loader);
        }
    }

    @Test
    void aThreadThatClosedARegistryKeepsNothingThatHoldsTheLibrarysClassLoader() throws Exception {
        assumeCollectingJvm();
        AtomicReference<Runnable> task = new AtomicReference<>();
        CountDownLatch closed = new CountDownLatch(1);
        CountDownLatch checked = new CountDownLatch(1);
        Thread closer = new Thread(() -> {
            task.getAndSet(null).run();
            closed.countDown();
            try {
                checked.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            WeakReference<ClassLoader> loader = runInALoaderOfItsOwn(task, closer, closed);
            assertTrue(collected(loader), "the thread that closed the registry keeps the library's class loader");
        } finally {
            checked.countDown();
            closer.join();
        }
    }
}
