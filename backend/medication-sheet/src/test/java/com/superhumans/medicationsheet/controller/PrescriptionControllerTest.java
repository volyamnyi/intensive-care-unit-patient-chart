package com.superhumans.medicationsheet.controller;

import com.superhumans.config.EnableTestExceptionHandler;
import com.superhumans.medicationsheet.dto.*;
import com.superhumans.medicationsheet.entity.*;
import com.superhumans.medicationsheet.mapper.*;
import com.superhumans.mis.MisService;
import com.superhumans.mis.dto.MedicineMisDTO;
import com.superhumans.exception.BusinessException;
import com.superhumans.exception.ErrorCode;
import com.superhumans.exception.NotFoundException;
import com.superhumans.medicationsheet.service.*;
import com.superhumans.service.AuditService;
import com.superhumans.service.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(PrescriptionController.class)
@EnableTestExceptionHandler
@AutoConfigureMockMvc(addFilters = false)
@Import({
    com.superhumans.config.SecurityConfig.class,
    PrescriptionListMapperImpl.class,
    PrescriptionItemMapperImpl.class,
    PrescriptionDayPartMapperImpl.class,
    MedicineCatalogMapperImpl.class
})
class PrescriptionControllerTest {

    private static final String TEST_DOCTOR_LOGIN = "testuser";
    private static final String TEST_NURSE_LOGIN = "nurse2";
    private static final String TEST_ADMIN_LOGIN = "admin";
    private static final Long TEST_DOCTOR_ID = 1L;
    private static final Long TEST_NURSE_ID = 2L;
    private static final Long TEST_HOD_ID = 4L;
    private static final String TEST_PATIENT_ID = "1001";
    private static final String TEST_MEDICINE_NAME = "Aspirin";
    private static final String TEST_DOSE = "50mg";
    private static final String TEST_ACTUAL_DOSE = "45mg";
    private static final String TEST_SECOND_PERSON_PASSWORD = "nurse123";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private com.superhumans.audit.DomainAuditEmitter auditEmitter;

    @MockitoBean
    private PrescriptionListService listService;

    @MockitoBean
    private LegacyImportService legacyImports;

    @MockitoBean
    private PrescriptionItemService itemService;

    @MockitoBean
    private PrescriptionExecutionService executionService;

    @MockitoBean
    private VitalSignService vitalSignService;

    @MockitoBean
    private com.superhumans.medicationsheet.pdf.PrescriptionPdfService prescriptionPdfService;

    @MockitoBean
    private MisService misService;

    @MockitoBean
    private MedicineCategoryResolver medicineCategoryResolver;

    @MockitoBean
    private com.superhumans.auth.JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private com.superhumans.repository.core.AuditLogRepository auditLogRepository;

    @MockitoBean
    private AuditService auditService;

    @MockitoBean
    private com.superhumans.audit.AuditEventRecorder auditEventRecorder;

    @MockitoBean
    private com.superhumans.audit.AuditClientIpResolver clientIpResolver;

    @MockitoBean(name = "permissionService")
    private PermissionService permissionService;

    private UUID listId;
    private UUID itemId;
    private UUID dayPartId;
    private PrescriptionList testList;

    @BeforeEach
    void setUp() {
        listId = UUID.randomUUID();
        itemId = UUID.randomUUID();
        dayPartId = UUID.randomUUID();

        testList = PrescriptionList.builder()
                .patientId(1001L)
                .documentName("Test Prescription")
                .status("Saved")
                .build();
        testList.setId(listId);

        when(jwtTokenProvider.validateToken(any())).thenReturn(true);
        when(jwtTokenProvider.getLoginFromToken(any())).thenReturn(TEST_DOCTOR_LOGIN);
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("DOCTOR");
        when(jwtTokenProvider.getUserIdFromToken(any())).thenReturn(TEST_DOCTOR_ID);
        when(permissionService.has(anyString())).thenReturn(true);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test void reopenImportRequiresPhysicianAndListPermission() throws Exception {
        for (String role : List.of("NURSE","ADMINISTRATOR","DOCTOR","HEAD_OF_DEPARTMENT")) {
            SecurityContextHolder.getContext().setAuthentication(
                    new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                            "test",8L,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_"+role))));
            boolean physician = role.equals("DOCTOR") || role.equals("HEAD_OF_DEPARTMENT");
            mockMvc.perform(post("/api/prescriptions/archive/{id}/reopen",listId)
                    .contentType("application/json").content("{\"patientId\":1001,\"version\":3}"))
                    .andExpect(physician ? status().isNoContent() : status().isForbidden());
        }
        when(permissionService.has("PRESCRIPTION_LIST_CREATE")).thenReturn(false);
        mockMvc.perform(post("/api/prescriptions/archive/{id}/reopen",listId)
                .contentType("application/json").content("{\"patientId\":1001,\"version\":3}"))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verify(listService,org.mockito.Mockito.times(2)).reopenImport(listId,1001L,3,8L);
    }

    @Test void onlyPrescribersCanConfirmRoute() throws Exception {
        for (String role : List.of("NURSE","ADMINISTRATOR","DOCTOR","HEAD_OF_DEPARTMENT")) {
            SecurityContextHolder.getContext().setAuthentication(
                    new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                            "test",8L,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_"+role))));
            boolean physician = role.equals("DOCTOR") || role.equals("HEAD_OF_DEPARTMENT");
            mockMvc.perform(put("/api/prescriptions/items/{id}/confirm-route",itemId)
                    .contentType("application/json").content("{\"medicineMethod\":\"Підшкірний\"}"))
                    .andExpect(physician ? status().isNoContent() : status().isForbidden());
        }
    }

    @Test
    void getByPatientIncludesReopenedImportWithLabel() throws Exception {
        when(legacyImports.importedIds(1001L)).thenReturn(java.util.Set.of(listId));
        when(listService.getByPatient(1001L)).thenReturn(List.of(testList));
        mockMvc.perform(get("/api/prescriptions").param("patientId", TEST_PATIENT_ID)
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].imported").value(true))
                .andExpect(jsonPath("$[0].status").value("Saved"));
    }

    @Test
    void getByPatient_keepsNativeClosedSheetAndExcludesImports() throws Exception {
        testList.setStatus("Finished");
        var archived = PrescriptionList.builder().patientId(1001L).status("Finished").build();
        archived.setId(UUID.randomUUID());
        when(legacyImports.importedIds(1001L)).thenReturn(java.util.Set.of(archived.getId()));
        when(listService.getByPatient(1001L)).thenReturn(List.of(archived, testList));

        mockMvc.perform(get("/api/prescriptions")
                        .param("patientId", TEST_PATIENT_ID)
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(listId.toString()))
                .andExpect(jsonPath("$[0].patientId").value(1001));
    }

    @Test
    void archiveRestrictsResultsToRequestedPatientAndRejectsInvalidScopes() throws Exception {
        when(legacyImports.archive(1001L, 0)).thenReturn(
                new com.superhumans.medicationsheet.legacy.LegacyImport.ArchivePage(List.of(), false));
        mockMvc.perform(get("/api/prescriptions/archive").param("patientId", TEST_PATIENT_ID)
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sheets").isArray());
        when(legacyImports.archive(null, 0)).thenReturn(
                new com.superhumans.medicationsheet.legacy.LegacyImport.ArchivePage(List.of(), true));
        mockMvc.perform(get("/api/prescriptions/archive").header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(true));
        mockMvc.perform(get("/api/prescriptions/archive").param("patientId", "")
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/prescriptions/archive").param("patientId", "0")
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getById_returnsPrescription() throws Exception {
        when(listService.getById(listId)).thenReturn(testList);

        mockMvc.perform(get("/api/prescriptions/{id}", listId)
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(listId.toString()))
                .andExpect(jsonPath("$.documentName").value("Test Prescription"));
    }

    @Test
    void create_returnsCreated() throws Exception {
        when(listService.create(1001L)).thenReturn(testList);

        mockMvc.perform(post("/api/prescriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientId\":\"" + TEST_PATIENT_ID + "\"}")
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientId").value(1001));
    }

    @Test
    void delete_returnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/prescriptions/{id}", listId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isNoContent());
    }

    @Test
    void close_returnsPrescription() throws Exception {
        PrescriptionList closed = PrescriptionList.builder()
                .patientId(1001L).status("Finished").build();
        closed.setId(listId);
        when(listService.getById(listId)).thenReturn(closed);

        mockMvc.perform(post("/api/prescriptions/{id}/close", listId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Finished"));
    }

    @Test
    void getItems_returnsList() throws Exception {
        PrescriptionItem item = PrescriptionItem.builder()
                .list(testList).medicineName("Aspirin").status("Active").build();
        item.setId(itemId);
        when(itemService.getByList(listId)).thenReturn(List.of(item));
        when(executionService.latestByDayPartIds(any())).thenReturn(Map.of());

        mockMvc.perform(get("/api/prescriptions/{listId}/items", listId)
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].medicineName").value("Aspirin"));
    }

    @Test
    void getItems_returnsExecutionActualTimeFields() throws Exception {
        // #443 wire contract: the latest execution's actual-time facts ride on
        // the day part; parts without an execution keep nulls and manual=false.
        PrescriptionItem item = itemWithDayAndParts("Aspirin");
        PrescriptionDayPart morning = item.getDays().get(0).getDayParts().get(0);
        PrescriptionExecution exec = PrescriptionExecution.builder()
                .administeredAt(LocalDateTime.parse("2026-01-15T10:30:07"))
                .dispensedAt(LocalDateTime.parse("2026-01-15T10:29:00"))
                .administeredAtManual(true)
                .build();
        exec.setId(UUID.randomUUID());
        when(itemService.getByList(listId)).thenReturn(List.of(item));
        when(executionService.latestByDayPartIds(any())).thenReturn(Map.of(morning.getId(), exec));

        mockMvc.perform(get("/api/prescriptions/{listId}/items", listId)
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].dayParts[0].executionId").value(exec.getId().toString()))
                .andExpect(jsonPath("$[0].dayParts[0].administeredAt").value("2026-01-15T10:30:07"))
                .andExpect(jsonPath("$[0].dayParts[0].dispensedAt").value("2026-01-15T10:29:00"))
                .andExpect(jsonPath("$[0].dayParts[0].administeredAtManual").value(true))
                .andExpect(jsonPath("$[0].dayParts[1].executionId").value(nullValue()))
                .andExpect(jsonPath("$[0].dayParts[1].administeredAt").value(nullValue()))
                .andExpect(jsonPath("$[0].dayParts[1].administeredAtManual").value(false));
    }

    @Test
    void reportSelectorIncludesClosedImportAndRequiresModuleAccess() throws Exception {
        testList.setStatus("Finished");
        when(legacyImports.importedIds(1001L)).thenReturn(java.util.Set.of(listId));
        when(listService.getByPatient(1001L)).thenReturn(List.of(testList));
        mockMvc.perform(get("/api/prescriptions/antibiotics/lists").param("patientId", TEST_PATIENT_ID)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].imported").value(true))
                .andExpect(jsonPath("$[0].id").value(listId.toString()));
        when(permissionService.has("MODULE_MEDICATION_ACCESS")).thenReturn(false);
        mockMvc.perform(get("/api/prescriptions/antibiotics/lists").param("patientId", TEST_PATIENT_ID)
                        .with(TestSecurityHelper.doctor())).andExpect(status().isForbidden());
    }

    @Test
    void reportRequiresPatientViewAndMedicationAccess() throws Exception {
        when(permissionService.has("PATIENT_VIEW")).thenReturn(false);
        mockMvc.perform(get("/api/prescriptions/{listId}/antibiotics", listId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isForbidden());
        when(permissionService.has("PATIENT_VIEW")).thenReturn(true);
        when(permissionService.has("MODULE_MEDICATION_ACCESS")).thenReturn(false);
        mockMvc.perform(get("/api/prescriptions/{listId}/antibiotics", listId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsMissingMethod() throws Exception {
        mockMvc.perform(post("/api/prescriptions/{listId}/items", listId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"medicineName\":\"Paracetamol\"}")
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void addItem_returnsCreated() throws Exception {
        PrescriptionItem item = PrescriptionItem.builder()
                .list(testList).medicineName("Paracetamol").status("Active").build();
        item.setId(itemId);
        when(medicineCategoryResolver.resolveMedicine("Paracetamol"))
                .thenReturn(new MedicineCategoryResolver.ResolvedMedicine(3L, null));
        when(itemService.addItem(eq(listId), eq("Paracetamol"), isNull(), eq("Пероральний"), eq("BID"),
                eq(3L), isNull(), isNull()))
                .thenReturn(item);

        mockMvc.perform(post("/api/prescriptions/{listId}/items", listId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"medicineName\":\"Paracetamol\",\"medicineMethod\":\"Пероральний\",\"regime\":\"BID\"}")
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicineName").value("Paracetamol"));
    }

    @Test
    void addItem_resolvesTheCategoryAndPackageFromMis_andNeverTrustsTheClient() throws Exception {
        // #467/#474: the category and the package come from MIS only. The
        // request body carries neither value, and the resolved ones are what
        // reach the write.
        PrescriptionItem item = PrescriptionItem.builder()
                .list(testList).medicineName("Amoxicillin").status("Active")
                .medicineCategoryId(7L)
                .medicinePackageName("Компоненти та препарати крові").build();
        item.setId(itemId);
        when(medicineCategoryResolver.resolveMedicine("Amoxicillin"))
                .thenReturn(new MedicineCategoryResolver.ResolvedMedicine(
                        7L, "Компоненти та препарати крові", "Антибіотики"));
        when(itemService.addItem(eq(listId), eq("Amoxicillin"), isNull(), eq("Пероральний"), isNull(), eq(7L),
                eq("Компоненти та препарати крові"), eq("Антибіотики")))
                .thenReturn(item);

        mockMvc.perform(post("/api/prescriptions/{listId}/items", listId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"medicineName\":\"Amoxicillin\",\"medicineMethod\":\"Пероральний\",\"medicineCategoryId\":1,"
                                + "\"medicinePackageName\":\"Spoofed package\"}")
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicineCategoryId").value(7))
                .andExpect(jsonPath("$.medicinePackageName").value("Компоненти та препарати крові"));

        verify(medicineCategoryResolver).resolveMedicine("Amoxicillin");
        verify(itemService).addItem(eq(listId), eq("Amoxicillin"), isNull(), eq("Пероральний"), isNull(), eq(7L),
                eq("Компоненти та препарати крові"), eq("Антибіотики"));
    }

    @Test
    void removeItem_returnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/prescriptions/items/{itemId}", itemId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isNoContent());
    }

    private PrescriptionItem itemWithDayAndParts(String medicineName) {
        PrescriptionItem item = PrescriptionItem.builder()
                .list(testList).medicineName(medicineName).status("Active").build();
        item.setId(itemId);

        PrescriptionItemDay day = PrescriptionItemDay.builder()
                .item(item)
                .dayDate(LocalDate.parse("2026-01-15"))
                .build();
        day.setId(UUID.randomUUID());

        for (String period : List.of("morning", "day", "evening", "night")) {
            PrescriptionDayPart part = PrescriptionDayPart.builder()
                    .day(day).period(period).dose("50mg")
                    .isPlanned(true).isPlannedFinished(false)
                    .isCompleted(false).isCompletedFinished(false)
                    .build();
            part.setId(UUID.randomUUID());
            day.getDayParts().add(part);
        }
        item.getDays().add(day);
        return item;
    }

    @Test
    void addDay_returnsCreated_withUpdatedItem() throws Exception {
        PrescriptionItem item = itemWithDayAndParts("Paracetamol");
        when(itemService.getListItem(eq(itemId))).thenReturn(item);

        mockMvc.perform(post("/api/prescriptions/items/{itemId}/days", itemId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(itemId.toString()))
                .andExpect(jsonPath("$.listId").value(listId.toString()))
                .andExpect(jsonPath("$.medicineName").value("Paracetamol"))
                .andExpect(jsonPath("$.dayParts").isArray())
                .andExpect(jsonPath("$.dayParts.length()").value(4))
                .andExpect(jsonPath("$.dayParts[0].period").value("morning"));

        verify(itemService).addDay(itemId);
        verify(itemService).getListItem(itemId);
    }

    @Test
    void extendDays_passesCountAndExpectedDate() throws Exception {
        when(itemService.getListItem(itemId)).thenReturn(itemWithDayAndParts("Paracetamol"));
        mockMvc.perform(post("/api/prescriptions/items/{itemId}/days", itemId)
                        .with(TestSecurityHelper.doctor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"count":3,"expectedEnd":"2026-12-31"}
                                """))
                .andExpect(status().isCreated());
        verify(itemService).addDays(itemId, 3, LocalDate.of(2026, 12, 31));
    }

    @Test
    void addDay_withHodRole_returnsCreated() throws Exception {
        PrescriptionItem item = itemWithDayAndParts("Paracetamol");
        when(itemService.getListItem(eq(itemId))).thenReturn(item);

        mockMvc.perform(post("/api/prescriptions/items/{itemId}/days", itemId)
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(itemId.toString()));
    }

    @Test
    void addDay_itemNotFound_returnsNotFound() throws Exception {
        when(itemService.addDay(eq(itemId)))
                .thenThrow(new NotFoundException("Item not found: " + itemId));

        mockMvc.perform(post("/api/prescriptions/items/{itemId}/days", itemId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Item not found: " + itemId));
    }

    @Test
    void removeDay_returnsNoContent() throws Exception {
        UUID dayId = UUID.randomUUID();
        mockMvc.perform(delete("/api/prescriptions/items/{itemId}/days/{dayId}", itemId, dayId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isNoContent());

        verify(itemService).removeDay(itemId, dayId, 1L);
    }

    @Test
    void removeDay_withHodRole_returnsNoContent() throws Exception {
        UUID dayId = UUID.randomUUID();
        mockMvc.perform(delete("/api/prescriptions/items/{itemId}/days/{dayId}", itemId, dayId)
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isNoContent());

        verify(itemService).removeDay(itemId, dayId, 4L);
    }

    @Test
    void removeDay_dayNotFound_returnsNotFound() throws Exception {
        UUID dayId = UUID.randomUUID();
        doThrow(new NotFoundException("Day not found: " + dayId))
                .when(itemService).removeDay(eq(itemId), eq(dayId), any());

        mockMvc.perform(delete("/api/prescriptions/items/{itemId}/days/{dayId}", itemId, dayId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Day not found: " + dayId));
    }

    @Test
    void removeDay_withExecutedParts_returnsUnprocessableEntity() throws Exception {
        UUID dayId = UUID.randomUUID();
        String ukMsg = "Р”РµРЅСЊ РјС–СЃС‚РёС‚СЊ РІРёРєРѕРЅР°РЅС– РїСЂРёР·РЅР°С‡РµРЅРЅСЏ, РІРёРґР°Р»РµРЅРЅСЏ РЅРµРјРѕР¶Р»РёРІРµ";
        doThrow(new BusinessException(ErrorCode.BUSINESS_RULE, ukMsg))
                .when(itemService).removeDay(eq(itemId), eq(dayId), any());

        mockMvc.perform(delete("/api/prescriptions/items/{itemId}/days/{dayId}", itemId, dayId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ErrorCode.BUSINESS_RULE))
                .andExpect(jsonPath("$.message").value(ukMsg));
    }

    @Test
    void removeDay_lastRemainingDay_returnsUnprocessableEntity() throws Exception {
        UUID dayId = UUID.randomUUID();
        String ukMsg = "Неможливо видалити останній день призначення";
        doThrow(new BusinessException(ErrorCode.BUSINESS_RULE, ukMsg))
                .when(itemService).removeDay(eq(itemId), eq(dayId), any());

        mockMvc.perform(delete("/api/prescriptions/items/{itemId}/days/{dayId}", itemId, dayId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ErrorCode.BUSINESS_RULE))
                .andExpect(jsonPath("$.message").value(ukMsg));
    }

    @Test
    void planDose_returnsDayPart() throws Exception {
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).build();
        part.setId(dayPartId);
        PrescriptionItemDay day = PrescriptionItemDay.builder().build();
        day.setId(UUID.randomUUID());
        part.setDay(day);
        when(itemService.planDose(eq(dayPartId), eq("50mg"), any(), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/plan", dayPartId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dose\":\"50mg\"}")
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dose").value("50mg"))
                .andExpect(jsonPath("$.isPlanned").value(true));
    }

    @Test
    void planDose_generatesDeterministicUuidFromAuthenticatedUser() throws Exception {
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).build();
        part.setId(dayPartId);
        when(itemService.planDose(eq(dayPartId), eq("50mg"), any(), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/plan", dayPartId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dose\":\"50mg\"}")
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isOk());

        UUID expectedUuid = UUID.nameUUIDFromBytes("1".getBytes());
        verify(itemService).planDose(eq(dayPartId), eq("50mg"), eq(expectedUuid), eq(1L));
    }

    @Test
    void completeDose_delegatesToTheTwoPersonExecutePath() throws Exception {
        // #359: complete used to mark the dose done on its own. It must now go
        // through PrescriptionExecutionService.execute, the single implementation
        // of the two-person rule.
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isCompleted(true).build();
        part.setId(dayPartId);
        when(executionService.execute(eq(dayPartId), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(PrescriptionExecution.builder().dayPart(part).build());

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/complete", dayPartId)
                        .with(TestSecurityHelper.nurse())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actualDose":"50mg","secondPersonLogin":"nurse2",
                                 "secondPersonPassword":"secret"}"""))
                .andExpect(status().isOk());

        verify(executionService).execute(eq(dayPartId), eq(2L), eq("user"),
                eq("50mg"), eq("nurse2"), eq("secret"), isNull(), isNull());
    }

    @Test
    void completeDose_forwardsActualTimeFields() throws Exception {
        // #443: the optional actual-time fields pass through to the service verbatim.
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isCompleted(true).build();
        part.setId(dayPartId);
        when(executionService.execute(eq(dayPartId), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(PrescriptionExecution.builder().dayPart(part).build());

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/complete", dayPartId)
                        .with(TestSecurityHelper.nurse())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actualDose":"50mg","secondPersonLogin":"nurse2",
                                 "secondPersonPassword":"secret",
                                 "administeredAt":"2026-01-15T10:30:07",
                                 "dispensedAt":"2026-01-15T10:29:00"}"""))
                .andExpect(status().isOk());

        verify(executionService).execute(eq(dayPartId), eq(2L), eq("user"),
                eq("50mg"), eq("nurse2"), eq("secret"),
                eq("2026-01-15T10:30:07"), eq("2026-01-15T10:29:00"));
    }

    @Test
    void completeDose_rejectsARequestWithoutADose() throws Exception {
        // The executed dose is a mandatory field of the request.
        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/complete", dayPartId)
                        .with(TestSecurityHelper.nurse()))
                .andExpect(status().isBadRequest());

        verify(executionService, never()).execute(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void completeDose_forwardsMissingSecondPersonCredentialsToTheService() throws Exception {
        // #467: the second-nurse confirmation is category-dependent, so the
        // controller cannot decide it - the service does (category 7 and unknown
        // categories => 400, every other category => executed without a witness).
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isCompleted(true).build();
        part.setId(dayPartId);
        when(executionService.execute(eq(dayPartId), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(PrescriptionExecution.builder().dayPart(part).build());

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/complete", dayPartId)
                        .with(TestSecurityHelper.nurse())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actualDose\":\"50mg\"}"))
                .andExpect(status().isOk());

        verify(executionService).execute(eq(dayPartId), eq(2L), eq("user"),
                eq("50mg"), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    void completeDose_forwardsBlankSecondPersonCredentialsToTheService() throws Exception {
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isCompleted(true).build();
        part.setId(dayPartId);
        when(executionService.execute(eq(dayPartId), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(PrescriptionExecution.builder().dayPart(part).build());

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/complete", dayPartId)
                        .with(TestSecurityHelper.nurse())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actualDose":"50mg","secondPersonLogin":" ",
                                 "secondPersonPassword":" "}"""))
                .andExpect(status().isOk());

        verify(executionService).execute(eq(dayPartId), eq(2L), eq("user"),
                eq("50mg"), eq(" "), eq(" "), isNull(), isNull());
    }

    @Test
    void cancelDose_generatesDeterministicUuidFromAuthenticatedUser() throws Exception {
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isPlannedFinished(true).build();
        part.setId(dayPartId);
        when(itemService.markPlannedFinished(eq(dayPartId), any(), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/cancel", dayPartId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isOk());

        UUID expectedUuid = UUID.nameUUIDFromBytes("1".getBytes());
        verify(itemService).markPlannedFinished(eq(dayPartId), eq(expectedUuid), eq(1L));
    }

    @Test
    void executeDose_returnsOk() throws Exception {
        mockMvc.perform(post("/api/prescriptions/day-parts/{dayPartId}/execute", dayPartId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actualDose\":\"" + TEST_ACTUAL_DOSE + "\",\"secondPersonLogin\":\"" + TEST_NURSE_LOGIN + "\",\"secondPersonPassword\":\"" + TEST_SECOND_PERSON_PASSWORD + "\"}")
                        .with(TestSecurityHelper.nurse()))
                .andExpect(status().isOk());

        verify(executionService).execute(eq(dayPartId), eq(TEST_NURSE_ID), eq("user"),
                eq(TEST_ACTUAL_DOSE), eq(TEST_NURSE_LOGIN), eq(TEST_SECOND_PERSON_PASSWORD),
                isNull(), isNull());
    }

    @Test
    void searchMedicineCatalog_returnsList() throws Exception {
        MedicineMisDTO med = MedicineMisDTO.builder()
                .id(1L)
                .name("Aspirin")
                .categoryRef(1)
                .ptgCode("N01")
                .build();
        when(misService.searchMedicineCatalog("Asp")).thenReturn(List.of(med));

        mockMvc.perform(get("/api/prescriptions/medicine-catalog")
                        .param("keyword", "Asp")
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Aspirin"));
    }

    // --- Role-based access tests ---

    @Test
    void getByPatient_withNurseRole_returnsOk() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("NURSE");
        when(listService.getByPatient(1001L)).thenReturn(List.of(testList));

        mockMvc.perform(get("/api/prescriptions")
                        .param("patientId", "1001")
                        .with(TestSecurityHelper.nurse()))
                .andExpect(status().isOk());
    }

    @Test
    void getByPatient_withHodRole_returnsOk() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        when(listService.getByPatient(1001L)).thenReturn(List.of(testList));

        mockMvc.perform(get("/api/prescriptions")
                        .param("patientId", "1001")
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isOk());
    }

    @Test
    void create_withHodRole_returnsCreated() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        when(listService.create(1001L)).thenReturn(testList);

        mockMvc.perform(post("/api/prescriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientId\":\"1001\"}")
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isCreated());
    }

    @Test
    void delete_withHodRole_returnsNoContent() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");

        mockMvc.perform(delete("/api/prescriptions/{id}", listId)
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isNoContent());
    }

    @Test
    void close_withHodRole_returnsPrescription() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        PrescriptionList closed = PrescriptionList.builder()
                .patientId(1001L).status("Finished").build();
        closed.setId(listId);
        when(listService.getById(listId)).thenReturn(closed);

        mockMvc.perform(post("/api/prescriptions/{id}/close", listId)
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Finished"));
    }

    @Test
    void planDose_withHodRole_returnsDayPart() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).build();
        part.setId(dayPartId);
        when(itemService.planDose(eq(dayPartId), eq("50mg"), any(), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/plan", dayPartId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dose\":\"50mg\"}")
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dose").value("50mg"));
    }

    @Test
    void completeDose_withNurseRole_returnsOk() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("NURSE");
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isCompleted(true).build();
        part.setId(dayPartId);
        when(executionService.execute(eq(dayPartId), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(PrescriptionExecution.builder().dayPart(part).build());

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/complete", dayPartId)
                        .with(TestSecurityHelper.nurse())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(twoPersonBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isCompleted").value(true));
    }

    @Test
    void completeDose_withHodRole_returnsOk() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isCompleted(true).build();
        part.setId(dayPartId);
        when(executionService.execute(eq(dayPartId), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(PrescriptionExecution.builder().dayPart(part).build());

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/complete", dayPartId)
                        .with(TestSecurityHelper.hod())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(twoPersonBody()))
                .andExpect(status().isOk());
    }

    private static String twoPersonBody() {
        return """
                {"actualDose":"50mg","secondPersonLogin":"nurse2","secondPersonPassword":"secret"}""";
    }

    @Test
    void cancelDose_withHodRole_returnsDayPart() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isPlannedFinished(true).build();
        part.setId(dayPartId);
        when(itemService.markPlannedFinished(eq(dayPartId), any(), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/cancel", dayPartId)
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPlannedFinished").value(true));
    }

    @Test
    void replanDose_returnsDayPart() throws Exception {
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isPlannedFinished(false).build();
        part.setId(dayPartId);
        when(itemService.restoreToPlanned(eq(dayPartId), any(), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/replan", dayPartId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPlanned").value(true))
                .andExpect(jsonPath("$.isPlannedFinished").value(false))
                .andExpect(jsonPath("$.dose").value("50mg"));

        UUID expectedUuid = UUID.nameUUIDFromBytes("1".getBytes());
        verify(itemService).restoreToPlanned(eq(dayPartId), eq(expectedUuid), eq(1L));
    }

    @Test
    void replanDose_withHodRole_returnsDayPart() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning").dose("50mg").isPlanned(true).isPlannedFinished(false).build();
        part.setId(dayPartId);
        when(itemService.restoreToPlanned(eq(dayPartId), any(), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/replan", dayPartId)
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPlannedFinished").value(false));
    }

    @Test
    void replanDose_withNurseRole_returnsForbidden() throws Exception {
        when(permissionService.has(eq("PRESCRIPTION_CREATE"))).thenReturn(false);
        when(permissionService.has(eq("PRESCRIPTION_EXECUTE"))).thenReturn(true);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/replan", dayPartId)
                        .with(TestSecurityHelper.nurse()))
                .andExpect(status().isForbidden());

        verify(itemService, never()).restoreToPlanned(any(), any(), any());
    }

    @Test
    void replanDose_partNotFound_returnsNotFound() throws Exception {
        when(itemService.restoreToPlanned(eq(dayPartId), any(), any()))
                .thenThrow(new NotFoundException("Day part not found: " + dayPartId));

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/replan", dayPartId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Day part not found: " + dayPartId));
    }

    @Test
    void replanDose_notCancelled_returnsUnprocessableEntity() throws Exception {
        String ukMsg = "Призначення не у статусі «Відмінено», повернення неможливе";
        when(itemService.restoreToPlanned(eq(dayPartId), any(), any()))
                .thenThrow(new BusinessException(ErrorCode.BUSINESS_RULE, ukMsg));

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/replan", dayPartId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ErrorCode.BUSINESS_RULE))
                .andExpect(jsonPath("$.message").value(ukMsg));
    }

    @Test
    void cancelAssignment_returnsUnplannedDayPart() throws Exception {
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("morning")
                .isPlanned(false).isPlannedFinished(false).isCompleted(false).isCompletedFinished(false).build();
        part.setId(dayPartId);
        when(itemService.cancelAssignment(eq(dayPartId), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/cancel-assignment", dayPartId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPlanned").value(false))
                .andExpect(jsonPath("$.isPlannedFinished").value(false))
                .andExpect(jsonPath("$.isCompleted").value(false));

        verify(itemService).cancelAssignment(eq(dayPartId), eq(1L));
    }

    @Test
    void cancelAssignment_withHodRole_returnsDayPart() throws Exception {
        when(jwtTokenProvider.getRoleFromToken(any())).thenReturn("HEAD_OF_DEPARTMENT");
        PrescriptionDayPart part = PrescriptionDayPart.builder()
                .period("day")
                .isPlanned(false).isPlannedFinished(false).isCompleted(false).isCompletedFinished(false).build();
        part.setId(dayPartId);
        when(itemService.cancelAssignment(eq(dayPartId), any())).thenReturn(part);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/cancel-assignment", dayPartId)
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPlanned").value(false));
    }

    @Test
    void cancelAssignment_withNurseRole_returnsForbidden() throws Exception {
        when(permissionService.has(eq("PRESCRIPTION_CREATE"))).thenReturn(false);
        when(permissionService.has(eq("PRESCRIPTION_EXECUTE"))).thenReturn(true);

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/cancel-assignment", dayPartId)
                        .with(TestSecurityHelper.nurse()))
                .andExpect(status().isForbidden());

        verify(itemService, never()).cancelAssignment(any(), any());
    }

    @Test
    void cancelAssignment_partNotFound_returnsNotFound() throws Exception {
        when(itemService.cancelAssignment(eq(dayPartId), any()))
                .thenThrow(new NotFoundException("Day part not found: " + dayPartId));

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/cancel-assignment", dayPartId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void cancelAssignment_onCompletedPart_returnsUnprocessableEntity() throws Exception {
        String ukMsg = "Виконане призначення не може бути відмінене";
        when(itemService.cancelAssignment(eq(dayPartId), any()))
                .thenThrow(new BusinessException(ErrorCode.BUSINESS_RULE, ukMsg));

        mockMvc.perform(put("/api/prescriptions/day-parts/{dayPartId}/cancel-assignment", dayPartId)
                        .with(TestSecurityHelper.doctor()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ErrorCode.BUSINESS_RULE))
                .andExpect(jsonPath("$.message").value(ukMsg));
    }

    @Test
    void executeDose_withHodRole_returnsOk() throws Exception {
        mockMvc.perform(post("/api/prescriptions/day-parts/{dayPartId}/execute", dayPartId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actualDose\":\"45mg\",\"secondPersonLogin\":\"nurse2\",\"secondPersonPassword\":\"nurse123\"}")
                        .with(TestSecurityHelper.hod()))
                .andExpect(status().isOk());

        verify(executionService).execute(eq(dayPartId), eq(4L), eq("user"),
                eq("45mg"), eq("nurse2"), eq("nurse123"), isNull(), isNull());
    }

    @Test
    void addDay_withNurseRole_returnsForbidden() throws Exception {
        when(permissionService.has(eq("PRESCRIPTION_CREATE"))).thenReturn(false);
        when(permissionService.has(eq("PRESCRIPTION_EXECUTE"))).thenReturn(true);

        mockMvc.perform(post("/api/prescriptions/items/{itemId}/days", itemId)
                        .with(TestSecurityHelper.nurse()))
                .andExpect(status().isForbidden());

        verify(itemService, never()).addDay(any());
    }

    @Test
    void removeDay_withNurseRole_returnsForbidden() throws Exception {
        UUID dayId = UUID.randomUUID();
        when(permissionService.has(eq("PRESCRIPTION_CREATE"))).thenReturn(false);
        when(permissionService.has(eq("PRESCRIPTION_EXECUTE"))).thenReturn(true);

        mockMvc.perform(delete("/api/prescriptions/items/{itemId}/days/{dayId}", itemId, dayId)
                        .with(TestSecurityHelper.nurse()))
                .andExpect(status().isForbidden());

        verify(itemService, never()).removeDay(any(), any(), any());
    }
}
