package com.superhumans.prosthesismanufacturing.service;

import com.superhumans.exception.BadRequestException;
import com.superhumans.prosthesismanufacturing.entity.EvidenceFile;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.entity.FlowInstanceStatus;
import com.superhumans.prosthesismanufacturing.entity.StepExecution;
import com.superhumans.prosthesismanufacturing.entity.StepExecutionStatus;
import com.superhumans.prosthesismanufacturing.repository.EvidenceFileRepository;
import com.superhumans.prosthesismanufacturing.repository.StepExecutionRepository;
import com.superhumans.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvidenceFileServiceTest {

    @Mock
    EvidenceFileRepository evidenceFileRepository;
    @Mock
    StepExecutionRepository executionRepository;
    @Mock
    FlowInstanceService instanceService;
    @Mock
    AuditService auditService;
    @Mock
    com.superhumans.audit.DomainAuditEmitter auditEmitter;

    EvidenceFileService service;

    @BeforeEach
    void setUp() {
        service = new EvidenceFileService(evidenceFileRepository, executionRepository,
                instanceService, auditService, auditEmitter);
    }

    @Test
    void uploadRejectsNonImageOrPdfMime() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        MockMultipartFile file = new MockMultipartFile("file", "notes.txt", "text/plain",
                "hello".getBytes());

        assertThatThrownBy(() -> service.upload(instanceId, executionId, file, 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("image and PDF");
        verify(evidenceFileRepository, never()).save(any());
    }

    @Test
    void uploadRejectsOversizedFile() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        byte[] big = new byte[(int) EvidenceFile.MAX_SIZE_BYTES + 1];
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", big);

        assertThatThrownBy(() -> service.upload(instanceId, executionId, file, 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("10 MB");
        verify(evidenceFileRepository, never()).save(any());
    }

    @Test
    void uploadValidImagePersistsWithChecksum() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        when(evidenceFileRepository.save(any())).thenAnswer(invocation -> {
            EvidenceFile saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", pngBytes());

        var response = service.upload(instanceId, executionId, file, 1L);

        ArgumentCaptor<EvidenceFile> captor = ArgumentCaptor.forClass(EvidenceFile.class);
        verify(evidenceFileRepository).save(captor.capture());
        assertThat(captor.getValue().getMimeType()).isEqualTo("image/png");
        assertThat(captor.getValue().getSizeBytes()).isEqualTo((long) pngBytes().length);
        assertThat(captor.getValue().getChecksum()).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(response.getChecksum()).isEqualTo(captor.getValue().getChecksum());
        verify(auditService).logAction(any(), any(), any(), any());
    }

    @Test
    void uploadDuplicateBytesReturnsExistingRow() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        when(evidenceFileRepository.save(any())).thenAnswer(invocation -> {
            EvidenceFile saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", pngBytes());

        var first = service.upload(instanceId, executionId, file, 1L);

        ArgumentCaptor<EvidenceFile> captor = ArgumentCaptor.forClass(EvidenceFile.class);
        verify(evidenceFileRepository).save(captor.capture());
        when(evidenceFileRepository.findByStepExecutionId(executionId))
                .thenReturn(java.util.List.of(captor.getValue()));

        var second = service.upload(instanceId, executionId, file, 1L);

        assertThat(second.getId()).isEqualTo(first.getId());
        verify(evidenceFileRepository, org.mockito.Mockito.times(1)).save(any());
    }

    @Test
    void uploadRejectsSvgFiles() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        MockMultipartFile file = new MockMultipartFile("file", "payload.svg",
                "image/svg+xml", "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes());

        assertThatThrownBy(() -> service.upload(instanceId, executionId, file, 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("SVG");
        verify(evidenceFileRepository, never()).save(any());
    }

    @Test
    void uploadRejectsContentThatDoesNotMatchDeclaredType() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        MockMultipartFile file = new MockMultipartFile("file", "evil.png",
                "image/png", "<script>alert(1)</script>".getBytes());

        assertThatThrownBy(() -> service.upload(instanceId, executionId, file, 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("does not match its declared type");
        verify(evidenceFileRepository, never()).save(any());
    }

    @Test
    void uploadSanitizesFileNameForContentDisposition() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        when(evidenceFileRepository.save(any())).thenAnswer(invocation -> {
            EvidenceFile saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
        MockMultipartFile file = new MockMultipartFile("file", "ph\u0007oto\"x\r\n.png",
                "image/png", pngBytes());

        service.upload(instanceId, executionId, file, 1L);

        ArgumentCaptor<EvidenceFile> captor = ArgumentCaptor.forClass(EvidenceFile.class);
        verify(evidenceFileRepository).save(captor.capture());
        assertThat(captor.getValue().getFileName())
                .doesNotContain("\"").doesNotContain("\r").doesNotContain("\n");
    }

    private byte[] pngBytes() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};
    }

    @Test
    void downloadByAnotherProsthetist_isDenied() {
        UUID fileId = UUID.randomUUID();
        EvidenceFile evidence = EvidenceFile.builder()
                .fileName("photo.png")
                .mimeType("image/png")
                .sizeBytes(3L)
                .fileData(new byte[]{1, 2, 3})
                .build();
        evidence.setId(fileId);
        FlowInstance instance = newInstance(UUID.randomUUID());
        instance.setAssignedUserId(99L);
        evidence.setStepExecution(executionFor(instance, UUID.randomUUID()));
        when(evidenceFileRepository.findById(fileId)).thenReturn(Optional.of(evidence));

        assertThatThrownBy(() -> service.download(fileId, 1L, false))
                .isInstanceOf(com.superhumans.exception.NotFoundException.class);
    }

    @Test
    void downloadAllowedForAdmin() {
        UUID fileId = UUID.randomUUID();
        EvidenceFile evidence = EvidenceFile.builder()
                .fileName("photo.png")
                .mimeType("image/png")
                .sizeBytes(3L)
                .fileData(new byte[]{1, 2, 3})
                .build();
        evidence.setId(fileId);
        FlowInstance instance = newInstance(UUID.randomUUID());
        instance.setAssignedUserId(99L);
        evidence.setStepExecution(executionFor(instance, UUID.randomUUID()));
        when(evidenceFileRepository.findById(fileId)).thenReturn(Optional.of(evidence));

        EvidenceFile result = service.download(fileId, 1L, true);

        assertThat(result.getId()).isEqualTo(fileId);
    }

    @Test
    void download_allowsOwner() {
        FlowInstance instance = newInstance(UUID.randomUUID());
        StepExecution execution = executionFor(instance, UUID.randomUUID());
        EvidenceFile evidence = evidenceFor(execution, UUID.randomUUID());
        when(evidenceFileRepository.findById(evidence.getId())).thenReturn(Optional.of(evidence));

        assertThat(service.download(evidence.getId(), 1L, false)).isSameAs(evidence);
    }

    @Test
    void download_allowsAdminViaAllowAll() {
        FlowInstance instance = newInstance(UUID.randomUUID());
        StepExecution execution = executionFor(instance, UUID.randomUUID());
        EvidenceFile evidence = evidenceFor(execution, UUID.randomUUID());
        when(evidenceFileRepository.findById(evidence.getId())).thenReturn(Optional.of(evidence));

        assertThat(service.download(evidence.getId(), 99L, true)).isSameAs(evidence);
    }

    @Test
    void download_rejectsNonOwner() {
        FlowInstance instance = newInstance(UUID.randomUUID());
        StepExecution execution = executionFor(instance, UUID.randomUUID());
        EvidenceFile evidence = evidenceFor(execution, UUID.randomUUID());
        when(evidenceFileRepository.findById(evidence.getId())).thenReturn(Optional.of(evidence));

        assertThatThrownBy(() -> service.download(evidence.getId(), 99L, false))
                .isInstanceOf(com.superhumans.exception.NotFoundException.class);
    }

    @Test
    void download_rejectsUnknownFile() {
        UUID fileId = UUID.randomUUID();
        when(evidenceFileRepository.findById(fileId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.download(fileId, 1L, false))
                .isInstanceOf(com.superhumans.exception.NotFoundException.class);
    }

    @Test
    void upload_rejectsWhenMaxFilesReached() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        List<EvidenceFile> ten = List.of(
                evidenceFor(execution, UUID.randomUUID()), evidenceFor(execution, UUID.randomUUID()),
                evidenceFor(execution, UUID.randomUUID()), evidenceFor(execution, UUID.randomUUID()),
                evidenceFor(execution, UUID.randomUUID()), evidenceFor(execution, UUID.randomUUID()),
                evidenceFor(execution, UUID.randomUUID()), evidenceFor(execution, UUID.randomUUID()),
                evidenceFor(execution, UUID.randomUUID()), evidenceFor(execution, UUID.randomUUID())
        );
        when(evidenceFileRepository.findByStepExecutionId(executionId)).thenReturn(ten);
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", pngBytes());

        assertThatThrownBy(() -> service.upload(instanceId, executionId, file, 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("10");
        verify(evidenceFileRepository, never()).save(any());
    }

    @Test
    void listByExecution_returnsTwoFiles() {
        UUID instanceId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        StepExecution execution = executionFor(instance, executionId);
        when(instanceService.requireOwner(instanceId, 1L, false)).thenReturn(instance);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        EvidenceFile f1 = evidenceFor(execution, UUID.randomUUID());
        EvidenceFile f2 = evidenceFor(execution, UUID.randomUUID());
        when(evidenceFileRepository.findByStepExecutionId(executionId)).thenReturn(List.of(f1, f2));

        var result = service.listByExecution(instanceId, executionId, 1L, false);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getId()).isEqualTo(f1.getId());
        assertThat(result.get(1).getId()).isEqualTo(f2.getId());
    }

    @Test
    void delete_happyOnInProgress() {
        UUID instanceId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        instance.setStatus(FlowInstanceStatus.IN_PROGRESS);
        StepExecution execution = executionFor(instance, UUID.randomUUID());
        execution.setStatus(StepExecutionStatus.IN_PROGRESS);
        EvidenceFile evidence = evidenceFor(execution, UUID.randomUUID());
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(evidenceFileRepository.findById(evidence.getId())).thenReturn(Optional.of(evidence));

        service.delete(instanceId, evidence.getId(), 1L);

        verify(evidenceFileRepository).delete(evidence);
        verify(auditService).logAction(any(), any(), any(), any());
    }

    @Test
    void delete_denyOnCompleted() {
        UUID instanceId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        instance.setStatus(FlowInstanceStatus.COMPLETED);
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);

        UUID fileId = UUID.randomUUID();
        assertThatThrownBy(() -> service.delete(instanceId, fileId, 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("видаляти");
        verify(evidenceFileRepository, never()).delete(any());
    }

    @Test
    void delete_denyWhenExecutionNotInProgress() {
        UUID instanceId = UUID.randomUUID();
        FlowInstance instance = newInstance(instanceId);
        instance.setStatus(FlowInstanceStatus.IN_PROGRESS);
        StepExecution execution = executionFor(instance, UUID.randomUUID());
        execution.setStatus(StepExecutionStatus.COMPLETED);
        EvidenceFile evidence = evidenceFor(execution, UUID.randomUUID());
        when(instanceService.lockOwnedInstance(instanceId, 1L)).thenReturn(instance);
        when(evidenceFileRepository.findById(evidence.getId())).thenReturn(Optional.of(evidence));

        assertThatThrownBy(() -> service.delete(instanceId, evidence.getId(), 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("активному");
    }

    private EvidenceFile evidenceFor(StepExecution execution, UUID fileId) {
        EvidenceFile evidence = EvidenceFile.builder()
                .stepExecution(execution)
                .fileName("img.png")
                .mimeType("image/png")
                .sizeBytes(10L)
                .checksum("abc")
                .fileData(new byte[] {1, 2, 3})
                .build();
        evidence.setId(fileId);
        return evidence;
    }

    private FlowInstance newInstance(UUID id) {
        FlowInstance instance = FlowInstance.builder()
                .templateId(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .assignedUserId(1L)
                .status(FlowInstanceStatus.IN_PROGRESS)
                .build();
        instance.setId(id);
        return instance;
    }

    private StepExecution executionFor(FlowInstance instance, UUID execId) {
        StepExecution execution = StepExecution.builder()
                .instance(instance)
                .stepId(UUID.randomUUID())
                .attemptNumber(1)
                .status(StepExecutionStatus.IN_PROGRESS)
                .build();
        execution.setId(execId);
        return execution;
    }
}
