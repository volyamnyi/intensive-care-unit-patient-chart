package com.superhumans.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import com.superhumans.icu.repository.EpisodeRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Local ICU identity/version read only. Does not assert completeness of the MIS roster. */
@Service
public class HandoverEpisodeReadAdapter implements HandoverEpisodeReader {
    private final EpisodeRepository episodes;
    private final HandoverPatientNameResolver names;

    public HandoverEpisodeReadAdapter(EpisodeRepository episodes) {
        this(episodes, null);
    }

    @Autowired
    public HandoverEpisodeReadAdapter(EpisodeRepository episodes, HandoverPatientNameResolver names) {
        this.episodes = episodes;
        this.names = names;
    }

    @Override
    public Optional<HandoverEpisodeReader.Episode> find(UUID id) {
        return episodes.findById(id).map(value -> new HandoverEpisodeReader.Episode(value.getId(),
                value.getPatientId(), names == null ? null : names.name(value.getPatientId()),
                value.getDepartmentId(), value.getHospitalizationId(),
                value.getVersion(), value.getStatus().name(), value.getWard(), value.getBedNumber()));
    }
}
