package consumer;

import lombok.RequiredArgsConstructor;

/** The Gradle tasks that the tests run in a project written from the guide. */
@RequiredArgsConstructor
enum GradleTask {

    TEST("test"),
    RUN("run");

    private final String text;

    /** The name of the task, as the command line takes it. */
    @Override
    public String toString() {
        return text;
    }
}
