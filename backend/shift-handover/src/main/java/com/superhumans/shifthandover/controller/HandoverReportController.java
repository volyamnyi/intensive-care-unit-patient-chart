package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverReportService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/handovers/{id}/reports")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverReportController {
    private final HandoverReportService service;
    private final HandoverUserContext users;

    public HandoverReportController(HandoverReportService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverReportService.ReportView create(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverReportService.ReportRequest request) {
        return service.create(users.actor(auth), id, request);
    }

    @GetMapping
    public HandoverReportService.ReportPage list(Authentication auth, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.list(users.actor(auth), id, page, size);
    }

    @GetMapping("/{reportId}")
    public HandoverReportService.ReportView get(Authentication auth, @PathVariable UUID id, @PathVariable UUID reportId) {
        return service.get(users.actor(auth), id, reportId);
    }

    @PostMapping("/draft-preview")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public ResponseEntity<byte[]> draft(Authentication auth, @PathVariable UUID id,
            @RequestParam int revision) {
        HandoverReportService.ReportDownload draft = service.draftPrint(users.actor(auth), id, revision);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(draft.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(draft.fileName()).build().toString())
                .header("X-Handover-Document-Status", "DRAFT_NOT_ACCEPTED")
                .header(HttpHeaders.ETAG, "\"" + draft.sha256() + "\"")
                .contentLength(draft.pdf().length)
                .body(draft.pdf());
    }

    @GetMapping("/{reportId}/pdf")
    public ResponseEntity<byte[]> pdf(Authentication auth, @PathVariable UUID id, @PathVariable UUID reportId) {
        HandoverReportService.ReportDownload download = service.download(users.actor(auth), id, reportId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.fileName()).build().toString())
                .header(HttpHeaders.ETAG, "\"" + download.sha256() + "\"")
                .contentLength(download.pdf().length)
                .body(download.pdf());
    }
}
