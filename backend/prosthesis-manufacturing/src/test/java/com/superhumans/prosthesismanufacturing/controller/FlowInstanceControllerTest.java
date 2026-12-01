package com.superhumans.prosthesismanufacturing.controller;

import tools.jackson.databind.ObjectMapper;
import com.superhumans.auth.JwtTokenProvider;
import com.superhumans.prosthesismanufacturing.dto.EvidenceFileResponse;
import com.superhumans.prosthesismanufacturing.dto.FlowInstanceResponse;
import com.superhumans.prosthesismanufacturing.dto.FlowInstancePageResponse;
import com.superhumans.prosthesismanufacturing.entity.EvidenceFile;
import com.superhumans.prosthesismanufacturing.entity.FlowInstanceStatus;
import com.superhumans.prosthesismanufacturing.service.EvidenceFileService;
import com.superhumans.prosthesismanufacturing.service.BrakService;
import com.superhumans.prosthesismanufacturing.service.DelegationService;
import com.superhumans.prosthesismanufacturing.service.FlowInstanceService;
import com.superhumans.repository.core.AuditLogRepository;
import com.superhumans.service.AuditService;
import com.superhumans.config.EnableTestExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(FlowInstanceController.class)
@EnableTestExceptionHandler
@Import(CurrentUser.class)
@AutoConfigureMockMvc(addFilters = false)
class FlowInstanceControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    com.superhumans.audit.DomainAuditEmitter auditEmitter;

    @MockitoBean
    FlowInstanceService instanceService;
    @MockitoBean
    EvidenceFileService evidenceFileService;
    @MockitoBean
    BrakService brakService;
    @MockitoBean
    DelegationService delegationService;
    @MockitoBean
    JwtTokenProvider jwtTokenProvider;
    @MockitoBean
    AuditLogRepository auditLogRepository;
    @MockitoBean
    AuditService auditService;
    /** PIB masking on the list endpoints consults PATIENT_VIEW (#411 item 3). */
    @MockitoBean
    com.superhumans.service.PermissionService permissionService;

    UUID instanceId = UUID.randomUUID();
    UUID executionId = UUID.randomUUID();
    UUID fileId = UUID.randomUUID();
    ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("prosthetist1", 1L,
                        List.of(new SimpleGrantedAuthority("ROLE_PROSTHETIST"))));
        when(instanceService.create(any(), eq(1L))).thenReturn(response());
        when(instanceService.listPage(any(), any(), eq(0), eq(50), any(Boolean.class))).thenReturn(new FlowInstancePageResponse(List.of(response()), 0, 50, 1, 1));
        when(instanceService.get(eq(instanceId), eq(1L), eq(false))).thenReturn(response());
        when(instanceService.getSnapshot(eq(instanceId), eq(1L), eq(false))).thenReturn(Map.of("stage", "check"));
        when(instanceService.start(eq(instanceId), eq(1L))).thenReturn(response());
        when(instanceService.completeStep(eq(instanceId), eq(executionId), any(), eq(1L))).thenReturn(response());
        when(instanceService.pause(eq(instanceId), any(), eq(1L))).thenReturn(response());
        when(instanceService.resume(eq(instanceId), eq(1L))).thenReturn(response());
        when(instanceService.fail(eq(instanceId), any(), any(), any(), eq(1L))).thenReturn(response());
        when(evidenceFileService.upload(eq(instanceId), eq(executionId), any(), eq(1L))).thenReturn(
                EvidenceFileResponse.builder().id(fileId).stepExecutionId(executionId).fileName("photo.png").mimeType("image/png").sizeBytes(3L).checksum("abc123").build());
        when(evidenceFileService.download(eq(fileId), eq(1L), eq(false))).thenReturn(
                EvidenceFile.builder().fileName("photo.png").mimeType("image/png").sizeBytes(3L).fileData(new byte[]{1, 2, 3}).build());
        when(instanceService.generateReport(eq(instanceId), eq(1L), eq(false))).thenReturn(new byte[]{0x25, 0x50, 0x44, 0x46});
    }

    @Test
    void create_returnsCreated() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post("/api/prosthesis-manufacturing/instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("orderId", UUID.randomUUID(), "templateId", UUID.randomUUID()))))
                .andExpect(status().isCreated());
    }

    @Test
    void list_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/prosthesis-manufacturing/instances"))
                .andExpect(status().isOk());
    }

    @Test
    void listPage_returnsBoundedPageMetadata() throws Exception {
        when(instanceService.listPage(any(), any(), eq(2), eq(1000), any(Boolean.class)))
                .thenReturn(new FlowInstancePageResponse(List.of(response()), 2, 100, 251, 3));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/prosthesis-manufacturing/instances/page")
                        .param("page", "2").param("size", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.totalElements").value(251))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void get_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/prosthesis-manufacturing/instances/{id}", instanceId))
                .andExpect(status().isOk());
    }

    @Test
    void snapshot_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/prosthesis-manufacturing/instances/{id}/snapshot", instanceId))
                .andExpect(status().isOk());
    }

    @Test
    void start_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post("/api/prosthesis-manufacturing/instances/{id}/start", instanceId))
                .andExpect(status().isOk());
    }

    @Test
    void completeStep_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/steps/{executionId}/complete",
                        instanceId, executionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("values", "{}"))))
                .andExpect(status().isOk());
    }

    @Test
    void pause_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/pause", instanceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("category", "VLC_PASSING"))))
                .andExpect(status().isOk());
    }

    @Test
    void resume_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/resume", instanceId))
                .andExpect(status().isOk());
    }

    @Test
    void fail_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/fail", instanceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("category", "technical", "description", "Зламано обладнання"))))
                .andExpect(status().isOk());
    }

    @Test
    void fail_rejectsMissingDescription() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/fail", instanceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("category", "technical"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void replacementEndpointIsGone() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/replacement", instanceId))
                .andExpect(status().isNotFound());
    }

    @Test
    void gateDecisionEndpointIsGone() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/gates/{gateId}/decision",
                        instanceId, UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("decision", "PASS"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void uploadEvidence_returnsCreated() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.multipart(
                        "/api/prosthesis-manufacturing/instances/{id}/evidence", instanceId)
                        .param("executionId", executionId.toString())
                        .file(new MockMultipartFile("file", "photo.png", "image/png", new byte[]{1, 2, 3})))
                .andExpect(status().isCreated());
    }

    @Test
    void downloadEvidence_returnsOk() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get(
                        "/api/prosthesis-manufacturing/instances/{id}/evidence/{fileId}",
                        instanceId, fileId))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"photo.png\""))
                .andExpect(content().contentType(MediaType.IMAGE_PNG));
    }

    @Test
    void generateReport_returnsPdf() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/pdf", instanceId))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"report_" + instanceId + ".pdf\""));
    }

    @Test
    void generateReport_getIsNotAllowed() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get(
                        "/api/prosthesis-manufacturing/instances/{id}/pdf", instanceId))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    void create_rejectsMissingRequiredFields() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post("/api/prosthesis-manufacturing/instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void completeStep_rejectsMissingValues() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/steps/{executionId}/complete",
                        instanceId, executionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void pause_rejectsMissingCategory() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/pause", instanceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void fail_rejectsMissingCategory() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(
                        "/api/prosthesis-manufacturing/instances/{id}/fail", instanceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    private FlowInstanceResponse response() {
        return FlowInstanceResponse.builder().id(instanceId).status(FlowInstanceStatus.NEW.name()).build();
    }
}
