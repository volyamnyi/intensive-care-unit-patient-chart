package com.superhumans.service;

import com.superhumans.handovercontract.HandoverEpisodeDirectory;
import com.superhumans.icu.repository.EpisodeRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Read-only adapter over active ICU episodes; no cross-feature repository leaks. */
@Service
public class HandoverEpisodeDirectoryAdapter implements HandoverEpisodeDirectory {
    private final EpisodeRepository episodes;

    public HandoverEpisodeDirectoryAdapter(EpisodeRepository episodes) {
        this.episodes = episodes;
    }

    @Override
    public List<Episode> listActiveByDepartment(UUID departmentId) {
        return episodes.findAllActiveByDepartmentId(departmentId).stream()
                .map(HandoverEpisodeDirectoryAdapter::episode)
                .toList();
    }

    private static Episode episode(com.superhumans.icu.entity.Episode value) {
        return new Episode(value.getId(), value.getPatientId(), value.getWard(), value.getBedNumber(),
                value.getStatus().name(), value.getVersion() == null ? 0 : value.getVersion());
    }
}