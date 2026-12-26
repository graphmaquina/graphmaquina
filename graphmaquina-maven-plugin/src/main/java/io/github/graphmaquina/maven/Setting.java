package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * One resolved compiler setting: the value the compiler will use, and how the build spells it, so a failure
 * can quote the very XML element or the very property a developer has to change.
 *
 * @param description how the build spells this setting, as {@code <name>value</name>} or {@code name=value}
 * @param value the value itself
 */
record Setting(@NonNull String description, @NonNull SettingValue value) {

    @Override
    public String toString() {
        return description;
    }
}
