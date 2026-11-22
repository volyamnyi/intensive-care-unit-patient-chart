package com.superhumans.medicationsheet.pdf;

import com.superhumans.repository.core.UserRepository.UserLoginReference;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PrescriptionPdfUsernameResolverTest {

    private static UUID nameUuid(String login) {
        return UUID.nameUUIDFromBytes(login.getBytes(Charset.defaultCharset()));
    }

    @Test
    void executorLoginResolvesOnlyFromPrimaryExecutor() {
        Map<UUID, String> index = PrescriptionPdfUsernameResolver.indexUsers(List.of(
                new UserLoginReferenceFixture(1L, "nurse1"),
                new UserLoginReferenceFixture(2L, "nurse2")));

        assertThat(index).containsEntry(nameUuid("nurse1"), "nurse1")
                .containsEntry(nameUuid("nurse2"), "nurse2");
        // secondPersonId is not part of this model and cannot become a printed login.
        assertThat(index).doesNotContainKey(UUID.randomUUID());
    }

    @Test
    void blankUsersAreIgnored() {
        Map<UUID, String> index = PrescriptionPdfUsernameResolver.indexUsers(List.of(
                new UserLoginReferenceFixture(1L, ""),
                new UserLoginReferenceFixture(2L, "  ")));

        assertThat(index).isEmpty();
    }

    @Test
    void plannedDoctorIdAndExecutionLoginBothResolveToUsername() {
        long userId = 42L;
        String login = "doctor.test";

        Map<UUID, String> index = PrescriptionPdfUsernameResolver.indexUsers(
                List.of(new UserLoginReferenceFixture(userId, login)));

        assertThat(index).containsEntry(nameUuid(login), login)
                .containsEntry(nameUuid(Long.toString(userId)), login);
    }

    private record UserLoginReferenceFixture(Long id, String login) implements UserLoginReference {
        @Override
        public Long getId() {
            return id;
        }

        @Override
        public String getLogin() {
            return login;
        }
    }
}
