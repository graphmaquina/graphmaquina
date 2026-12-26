package io.github.graphmaquina.example.profile;

import io.github.graphmaquina.annotation.GraphProperty;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * A profile that a user fills in. The machine reads and writes its state, which starts at DRAFT; the application sets
 * the name and the address as they arrive, and an empty text stands for the one not given yet.
 */
@RequiredArgsConstructor
public final class Profile {

    @GraphProperty
    @Getter
    @NonNull
    private final String id;
    @GraphProperty
    @Getter
    private ProfileStatus status = ProfileStatus.DRAFT;
    @Getter
    private String nameText = "";
    @Getter
    private String addressText = "";

    public void setStatus(@NonNull ProfileStatus status) {
        this.status = status;
    }

    public void setName(@NonNull String nameText) {
        this.nameText = nameText;
    }

    public void setAddress(@NonNull String addressText) {
        this.addressText = addressText;
    }

    @Override
    public String toString() {
        return "Profile#" + id;
    }
}
