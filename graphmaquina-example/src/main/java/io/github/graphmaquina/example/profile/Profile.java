package io.github.graphmaquina.example.profile;

import io.github.graphmaquina.annotation.GraphProperty;
import java.util.Optional;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * A profile that a user fills in. The machine reads and writes its state, which starts at DRAFT; the application sets
 * the name and the address as they arrive, and each is absent until it does.
 */
@Getter
@RequiredArgsConstructor
public final class Profile {

    @GraphProperty
    @NonNull
    private final ProfileId id;
    @GraphProperty
    private ProfileStatus status = ProfileStatus.DRAFT;
    private Optional<ProfileName> name = Optional.empty();
    private Optional<PostalAddress> address = Optional.empty();

    public void setStatus(@NonNull ProfileStatus status) {
        this.status = status;
    }

    public void setName(@NonNull ProfileName name) {
        this.name = Optional.of(name);
    }

    public void setAddress(@NonNull PostalAddress address) {
        this.address = Optional.of(address);
    }

    @Override
    public String toString() {
        return "Profile#" + id;
    }
}
