package com.superhumans.medicationsheet.pdf;

import com.superhumans.repository.core.UserRepository.UserLoginReference;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Inverse of the primary executor key written by PrescriptionExecutionService. */
final class PrescriptionPdfUsernameResolver {
    private PrescriptionPdfUsernameResolver() { }

    /** Index both execution UUIDs (login-derived) and planned-dose UUIDs (database-id-derived). */
    static Map<UUID, String> indexUsers(List<UserLoginReference> users) {
        Map<UUID, String> result = new HashMap<>();
        for (UserLoginReference user : users) {
            String login = user.getLogin();
            if (!PrescriptionPdfSnapshot.present(login)) {
                continue;
            }
            add(result, UUID.nameUUIDFromBytes(login.getBytes(Charset.defaultCharset())), login);
            if (user.getId() != null) {
                add(result, UUID.nameUUIDFromBytes(user.getId().toString().getBytes(Charset.defaultCharset())), login);
            }
        }
        return Map.copyOf(result);
    }

    private static void add(Map<UUID, String> result, UUID id, String login) {
        if (id == null || !PrescriptionPdfSnapshot.present(login)) {
            return;
        }
        // A collision cannot establish authorship. Keep the ambiguity even on a third match.
        result.merge(id, login, (a, b) -> a.equals(b) ? a : "");
    }
}
