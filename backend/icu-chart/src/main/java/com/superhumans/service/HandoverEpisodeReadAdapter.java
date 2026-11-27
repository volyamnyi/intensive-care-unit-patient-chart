package com.superhumans.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import com.superhumans.icu.repository.EpisodeRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Local ICU identity/version read only. Does not assert completeness of the MIS roster. */
@Service
public class HandoverEpisodeReadAdapter implements HandoverEpisodeReader {
    private final EpisodeRepository episodes;

    public HandoverEpisodeReadAdapter(EpisodeRepository episodes) {
        this.episodes = episodes;
    }

    @Override
    public Optional<HandoverEpisodeReader.Episode> find(UUID id) {
        return episodes.findById(id).map(value -> new HandoverEpisodeReader.Episode(value.getId(),
                value.getPatientId(), value.getDepartmentId(), value.getHospitalizationId(),
                value.getVersion(), value.getStatus().name(), value.getWard(), value.getBedNumber()));
    }
}
