package io.github.graphmaquina.example.profile;

import static io.github.graphmaquina.example.profile.ProfileStatus.COMPLETE;
import static io.github.graphmaquina.example.profile.ProfileStatus.DRAFT;
import static io.github.graphmaquina.example.profile.ProfileStatus.NAMED;
import static io.github.graphmaquina.example.profile.ProfileTransition.EDIT;
import static io.github.graphmaquina.example.profile.ProfileTransition.NAME;
import static io.github.graphmaquina.test.GraphAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.IgnoreReason;
import io.github.graphmaquina.api.Outcome;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The profile's advance-only chain, asserted through the public testing API. Saving a profile commits its edit and
 * takes no automatic edge, however complete the data is; {@code advance} takes the name and then the address in one
 * call.
 */
class ProfileFlowTest {

    final ProfileMachines machines = ProfileMachinesRuntime.builder().build();
    final Profiles profiles = machines.profiles();

    @AfterEach
    void close() {
        machines.close();
    }

    @Test
    void theGraphTakesItsAutomaticEdgesOnlyOnAdvance() {
        assertThat(profiles.definition()).hasAutomaticChain(AutomaticChain.ON_ADVANCE);
    }

    @Test
    void anEditCommitsWithoutChaining() {
        Profile profile = new Profile(new ProfileId("p1"));
        profile.setName(new ProfileName("Ada"));
        profile.setAddress(new PostalAddress("1 Main Street"));

        Outcome<Profile, ProfileStatus, ProfileTransition> outcome = profiles.edit(profile);

        assertThat(outcome).isApplied().requestedTransition(EDIT).movedTo(DRAFT).hasEntityState(Profile::status, DRAFT);
        assertTrue(outcome.automaticSteps().isEmpty());
        assertEquals(DRAFT, profile.status());
    }

    @Test
    void advanceCompletesTheProfileInOneCall() {
        Profile profile = new Profile(new ProfileId("p2"));
        profile.setName(new ProfileName("Ada"));
        profile.setAddress(new PostalAddress("1 Main Street"));
        profiles.edit(profile);

        Outcome<Profile, ProfileStatus, ProfileTransition> outcome = profiles.advance(profile);

        assertThat(outcome).isApplied().requestedTransition(NAME).hasEntityState(Profile::status, COMPLETE)
                .automaticSteps().forEntity(ProfilesRuntime.KEY, profile).single().isDone().outcome().isApplied()
                .requestedTransition(ProfileTransition.COMPLETE).movedTo(COMPLETE);
    }

    @Test
    void advanceWaitsForTheNameAndThenForTheAddress() {
        Profile profile = new Profile(new ProfileId("p3"));

        assertThat(profiles.advance(profile)).isIgnored().hasReason(IgnoreReason.NO_CANDIDATE_ADMITTED)
                .rejections().single().transition(NAME).hasReason("the profile has no name");
        assertEquals(DRAFT, profile.status());

        profile.setName(new ProfileName("Ada"));
        assertThat(profiles.advance(profile)).isApplied().requestedTransition(NAME)
                .hasEntityState(Profile::status, NAMED)
                .automaticBlock().rejections().single().transition(ProfileTransition.COMPLETE)
                .hasReason("the profile has no address");
        assertEquals(Optional.of(new ProfileName("Ada")), profile.name());
        assertEquals(Optional.empty(), profile.address());
    }

    @Test
    void aBlankNameOrAddressIsRefused() {
        for (String blank : List.of("", " ", "\t\n")) {
            assertEquals("the name of a profile must not be blank",
                    assertThrows(IllegalArgumentException.class, () -> new ProfileName(blank)).getMessage());
            assertEquals("the address of a profile must not be blank",
                    assertThrows(IllegalArgumentException.class, () -> new PostalAddress(blank)).getMessage());
        }
        assertEquals("Ada", new ProfileName("Ada").toString());
        assertEquals("1 Main Street", new PostalAddress("1 Main Street").toString());
        assertThrows(NullPointerException.class, () -> new ProfileName(null));
        assertThrows(NullPointerException.class, () -> new PostalAddress(null));
    }
}
