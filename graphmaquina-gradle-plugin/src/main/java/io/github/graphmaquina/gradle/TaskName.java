package io.github.graphmaquina.gradle;

import lombok.NonNull;

/**
 * The name of a Gradle task, as a build script gives it to {@code tasks.named}. A task printed whole reads
 * {@code task ':compileJava'} instead, and a refusal that names two tasks says one each way.
 */
record TaskName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
