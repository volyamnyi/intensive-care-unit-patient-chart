package com.superhumans.service;

import com.superhumans.handovercontract.HandoverDepartmentReader;
import com.superhumans.icu.entity.EpisodeStatus;
import com.superhumans.icu.repository.EpisodeRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** Read-only adapter over episodes; it does not create or rename departments. */
@Service
public class HandoverDepartmentReadAdapter implements HandoverDepartmentReader {
    private final EpisodeRepository episodes;

    public HandoverDepartmentReadAdapter(EpisodeRepository episodes) {
        this.episodes = episodes;
    }

    @Override
    public List<Department> list() {
        return episodes.countActiveByDepartment(EpisodeStatus.ACTIVE).stream()
                .map(row -> new Department(row.getDepartmentId(), row.getActiveEpisodes()))
                .toList();
    }
}