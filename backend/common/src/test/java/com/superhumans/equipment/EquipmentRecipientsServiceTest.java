package com.superhumans.equipment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.superhumans.equipment.EquipmentRecipientsService.InvalidFieldException;
import com.superhumans.equipment.EquipmentRecipientsService.Recipients;
import com.superhumans.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

class EquipmentRecipientsServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final EquipmentCommandExecutor commands = mock(EquipmentCommandExecutor.class);
    private final EquipmentRecipientsService service = new EquipmentRecipientsService(jdbc, commands);

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"bad", "two words@example.org", "a@example.org,b@example.org",
            "Name<a@example.org>", "valid@example.org;\r\nmissing@"})
    void invalidListIdentifiesTheFieldBeforeStartingACommand(String invalid) {
        String valid = " A@example.org ; ;\r\na@example.org ";
        assertThatThrownBy(() -> service.update(new Recipients(invalid, valid, 0), 1L))
                .isInstanceOf(InvalidFieldException.class)
                .extracting("field").isEqualTo("faults");
        assertThatThrownBy(() -> service.update(new Recipients(valid, invalid, 0), 1L))
                .isInstanceOf(InvalidFieldException.class)
                .extracting("field").isEqualTo("missed");
        verifyNoInteractions(jdbc, commands);
    }

    @Test
    void missingOrInvalidCommandMetadataCannotStartAnUpdate() {
        Recipients clear = new Recipients("", "", 0);
        assertThatThrownBy(() -> service.update(null, 1L)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(clear, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(clear, 0L)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(new Recipients("", "", null), 1L))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(new Recipients("", "", -1), 1L))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(jdbc, commands);
    }
}
