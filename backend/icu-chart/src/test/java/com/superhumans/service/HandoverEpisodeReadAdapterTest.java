package com.superhumans.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.superhumans.icu.entity.Episode;
import com.superhumans.icu.entity.EpisodeStatus;
import com.superhumans.icu.repository.EpisodeRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class HandoverEpisodeReadAdapterTest {
    @Test
    void returnsStoredEpisodeIdentityScopeAndVersionWithoutInferringMappings() {
        EpisodeRepository repository = mock(EpisodeRepository.class);
        UUID id = UUID.randomUUID();
        UUID department = UUID.randomUUID();
        UUID hospitalization = UUID.randomUUID();
        Episode value = Episode.builder().patientId(900001L).departmentId(department)
                .hospitalizationId(hospitalization).status(EpisodeStatus.ACTIVE).ward("Demo").bedNumber("1").build();
        value.setId(id);
        value.setVersion(4);
        when(repository.findById(id)).thenReturn(Optional.of(value));
        var reference = new HandoverEpisodeReadAdapter(repository).find(id).orElseThrow();
        assertEquals(id, reference.id());
        assertEquals(department, reference.departmentId());
        assertEquals(hospitalization, reference.hospitalizationId());
        assertEquals(900001L, reference.patientId());
        assertEquals(4, reference.version());
        assertEquals("ACTIVE", reference.status());
        verify(repository).findById(id);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void missingEpisodeIsNotSynthesizedFromPatientOrDepartment() {
        EpisodeRepository repository = mock(EpisodeRepository.class);
        when(repository.findById(any())).thenReturn(Optional.empty());
        assertTrue(new HandoverEpisodeReadAdapter(repository).find(UUID.randomUUID()).isEmpty());
    }
}
