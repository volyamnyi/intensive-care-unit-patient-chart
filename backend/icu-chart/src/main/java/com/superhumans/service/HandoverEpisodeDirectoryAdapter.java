package com.superhumans.service;

import com.superhumans.handovercontract.HandoverEpisodeDirectory;
import com.superhumans.icu.repository.EpisodeRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Read-only adapter over active ICU episodes; no cross-feature repository leaks. */
@Service
public class HandoverEpisodeDirectoryAdapter implements HandoverEpisodeDirectory {
    private final EpisodeRepository episodes;
    private final HandoverPatientNameResolver names;

    public HandoverEpisodeDirectoryAdapter(EpisodeRepository episodes) {
        this(episodes, null);
    }

    @Autowired
    public HandoverEpisodeDirectoryAdapter(EpisodeRepository episodes, HandoverPatientNameResolver names) {
        this.episodes = episodes;
        this.names = names;
    }

    @Override
    public List<Episode> listActiveByDepartment(UUID departmentId) {
        return episodes.findAllActiveByDepartmentId(departmentId).stream()
                .map(value -> episode(value))
                .toList();
    }

    private Episode episode(com.superhumans.icu.entity.Episode value) {
        return new Episode(value.getId(), value.getPatientId(),
                names == null ? null : names.name(value.getPatientId()), value.getWard(), value.getBedNumber(),
                value.getStatus().name(), value.getVersion() == null ? 0 : value.getVersion());
    }
}