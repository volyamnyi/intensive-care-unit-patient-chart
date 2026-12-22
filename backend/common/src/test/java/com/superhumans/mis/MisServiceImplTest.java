package com.superhumans.mis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.superhumans.exception.BadRequestException;
import com.superhumans.mis.dto.DocumentMisDTO;
import com.superhumans.mis.dto.MedicineMisDTO;
import com.superhumans.mis.dto.PatientDTO;
import com.superhumans.service.AuditService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit tests for the real MIS {@link MisServiceImpl}: exact 14-field patient
 * contract parsing ({@code spiPatientProsthesCheck}), the 16-field
 * {@link MedicineMisDTO} mapping, the tri-state {@code itemKindIsDisabled}
 * flag, and the empty / filter / error behaviour of each SPI wrapper.
 *
 * <p>The client transport is a Mockito double (no Spring, no credentials): the
 * contract under test is the parsing/filtering done by the service itself,
 * while the live HTTP layer is exercised separately by
 * {@code MisRealHttpChainTest}.
 */
class MisServiceImplTest {

    private MisApiClient client;
    private AuditService audit;
    private MisServiceImpl service;
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        client = mock(MisApiClient.class);
        audit = mock(AuditService.class);
        service = new MisServiceImpl(client, audit, meterRegistry);
    }

    private JsonNode json(String body) {
        try {
            return mapper.readTree(body);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void stubPatientList(String wrapperJson) {
        when(client.callMethod(MisServiceImpl.SPI_PATIENT_PROCEDURE)).thenReturn(json(wrapperJson));
    }

    private void stubMedicineList(String wrapperJson) {
        when(client.callMethod(MisServiceImpl.SPI_MEDICINE_PROCEDURE)).thenReturn(json(wrapperJson));
    }

    private void stubDocumentList(String wrapperJson) {
        String procedure = wrapperJson.contains("spiDocumentLowerProsthesCheck")
                || wrapperJson.contains("\"documentTemplateID\":121")
                ? MisServiceImpl.SPI_LOWER_DOCUMENT_PROCEDURE
                : MisServiceImpl.SPI_UPPER_DOCUMENT_PROCEDURE;
        when(client.callMethod(eq(procedure), any(MisApiClient.Param.class)))
                .thenReturn(json(wrapperJson));
    }

    // ---------------------- patient parsing ----------------------

    @Test
    void searchPatients_parsesExact14FieldContract_andFiltersByQuery() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":13372,"fullName":"Сидоренко Василь Тестович","birthDate":"1962-07-08T00:00:00",
                   "sexCode":"MAL","address":"Україна, Дніпропетровська область, Васильківський р-н",
                   "phone":"380631234567","email":"vasyl.syd@mail.com","bloodGroup":"O","rhFactor":"NEG",
                   "departmentId":19,"room":"411A-Тестова","bed":"Лжко №1\\n","doctorName":"Ямний В. М."},
                  {"id":13373,"fullName":"Бондаренко Тетяна Тестівна","birthDate":"1990-05-12T00:00:00",
                   "sexCode":"FEM","phone":"380501112233","email":"t.bond@mail.com","bloodGroup":"A","rhFactor":"POS",
                   "departmentId":19,"room":"611A-Тестова","bed":"Лжко №3\\n","doctorName":"Ямний В. М."}
                ]}
                """);

        List<PatientDTO> all = service.searchPatients(null);
        assertThat(all).hasSize(2);
        PatientDTO first = all.get(0);
        assertThat(first.getId()).isEqualTo(13372L);
        assertThat(first.getFullName()).isEqualTo("Сидоренко Василь Тестович");
        assertThat(first.getBirthDate()).isEqualTo(LocalDateTime.of(1962, 7, 8, 0, 0, 0));
        assertThat(first.getSexCode()).isEqualTo("MAL");
        assertThat(first.getAddress()).isEqualTo("Україна, Дніпропетровська область, Васильківський р-н");
        assertThat(first.getPhone()).isEqualTo("380631234567");
        assertThat(first.getEmail()).isEqualTo("vasyl.syd@mail.com");
        assertThat(first.getBloodGroup()).isEqualTo("O");
        assertThat(first.getRhFactor()).isEqualTo("NEG");
        assertThat(first.getDepartmentId()).isEqualTo(19L);
        assertThat(first.getRoom()).isEqualTo("411A-Тестова");
        assertThat(first.getBed()).isEqualTo("Лжко №1\n");
        assertThat(first.getDoctorName()).isEqualTo("Ямний В. М.");
        assertThat(first.getPatientStatus()).isNull();

        // second row: optional address absent stays null, datetime parses
        PatientDTO second = all.get(1);
        assertThat(second.getFullName()).isEqualTo("Бондаренко Тетяна Тестівна");
        assertThat(second.getSexCode()).isEqualTo("FEM");
        assertThat(second.getDepartmentId()).isEqualTo(19L);
        assertThat(second.getAddress()).isNull();
        assertThat(second.getBirthDate()).isEqualTo(LocalDateTime.of(1990, 5, 12, 0, 0, 0));

        // search filters on fullName, phone and numeric id
        assertThat(service.searchPatients("сидоренко")).hasSize(1);
        assertThat(service.searchPatients("13373")).hasSize(1);
        assertThat(service.searchPatients("380501112233")).hasSize(1);
        assertThat(service.searchPatients("zzz-no-such")).isEmpty();
    }

    @Test
    void searchPatients_acceptsDateOnlyBirthDate_andIgnoresUnknownKeys() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":13385,"fullName":"Мартинюк Людмила Тестівна","birthDate":"1983-09-11",
                   "sexCode":"FEM","departmentId":27,"bed":"Поліклінічне відділення",
                   "doctorName":"Ямний В. М.","legacyExternalId":"EXT-9","patientHeight":170}
                ]}
                """);

        List<PatientDTO> all = service.searchPatients(null);
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getBirthDate()).isEqualTo(LocalDateTime.of(1983, 9, 11, 0, 0, 0));
        assertThat(all.get(0).getDepartmentId()).isEqualTo(27L);
    }

    @Test
    void getPatient_returnsMatch_byId() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":900001,"fullName":"Snihko Ivan Petrovych","departmentId":19},
                  {"id":900002,"fullName":"Gavryluk Olena Mykolaivna","departmentId":27}
                ]}
                """);
        assertThat(service.getPatient(900001L)).isPresent();
        assertThat(service.getPatient(900001L).get().getFullName()).isEqualTo("Snihko Ivan Petrovych");
        assertThat(service.getPatient(999999L)).isEmpty();
    }

    @Test
    void getAllPatients_readsPatientStatus() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":1,"fullName":"Moved","patientStatus":"MOV"},
                  {"id":2,"fullName":"Done","patientStatus":"CMP"},
                  {"id":3,"fullName":"Plain"}
                ]}
                """);
        List<PatientDTO> all = service.getAllPatients();
        assertThat(all).hasSize(3);
        assertThat(all.get(0).getPatientStatus()).isEqualTo("MOV");
        assertThat(all.get(1).getPatientStatus()).isEqualTo("CMP");
        assertThat(all.get(2).getPatientStatus()).isNull();
    }

    @Test
    void unrecognized200Envelope_isCountedAndDoesNotLeakValues() {
        stubPatientList("{\"unexpectedWrapper\":[{\"patientName\":\"private-value\"}]}");

        assertThat(service.getPatientsUnderTreatment()).isEmpty();
        assertThat(meterRegistry.get("mis.response.unrecognized_envelope").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void patientStatus_passesThroughUnknownAndAbsent() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":1,"fullName":"A","patientStatus":"XYZ"},
                  {"id":2,"fullName":"B"}
                ]}
                """);
        List<PatientDTO> all = service.searchPatients(null);
        assertThat(all).hasSize(2);
        assertThat(all.get(0).getPatientStatus()).isEqualTo("XYZ");
        assertThat(all.get(1).getPatientStatus()).isNull();
    }

    @Test
    void isUnderTreatment_matrix() {
        assertThat(MisService.isUnderTreatment(null)).isTrue();
        assertThat(MisService.isUnderTreatment(PatientDTO.builder().build())).isTrue();
        assertThat(MisService.isUnderTreatment(
                PatientDTO.builder().patientStatus("  ").build())).isTrue();
        assertThat(MisService.isUnderTreatment(
                PatientDTO.builder().patientStatus("XYZ").build())).isTrue();
        for (String code : List.of("PRG", "PLN", "RES", "RET", "REP", "AWY")) {
            assertThat(MisService.isUnderTreatment(
                    PatientDTO.builder().patientStatus(code).build())).isTrue();
        }
        for (String code : List.of("MOV", "CMP", "CNC", "REJ", "CLS", "DED")) {
            assertThat(MisService.isUnderTreatment(
                    PatientDTO.builder().patientStatus(code).build())).isFalse();
        }
    }

    @Test
    void getPatientsUnderTreatment_excludesTerminalStatuses() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":1,"fullName":"Active","patientStatus":null},
                  {"id":2,"fullName":"Moved","patientStatus":"MOV"},
                  {"id":3,"fullName":"Done","patientStatus":"CMP"},
                  {"id":4,"fullName":"Cancelled","patientStatus":"CNC"},
                  {"id":5,"fullName":"Rejected","patientStatus":"REJ"},
                  {"id":6,"fullName":"Future","patientStatus":"XYZ"}
                ]}
                """);
        List<PatientDTO> treatment = service.getPatientsUnderTreatment();
        assertThat(treatment).extracting(PatientDTO::getId).containsExactly(1L, 6L);
        assertThat(service.getAllPatients()).hasSize(6);
    }

    @Test
    void getAllPatients_returnsEmpty_whenNoKnownWrapperKey() {
        when(client.callMethod(MisServiceImpl.SPI_PATIENT_PROCEDURE))
                .thenReturn(json("{\"unrelated\":[]}"));
        assertThat(service.getAllPatients()).isEmpty();
    }

    @Test
    void getAllPatients_propagatesClientFailure() {
        when(client.callMethod(MisServiceImpl.SPI_PATIENT_PROCEDURE))
                .thenThrow(new MisApiException("MIS API call failed: spiPatientProsthesCheck"));
        try {
            service.getAllPatients();
            throw new AssertionError("expected MisApiException");
        } catch (MisApiException expected) {
            assertThat(expected.getMessage()).contains("MIS API call failed");
        }
    }

    // ---------------------- patient pool paging ----------------------

    private void stubPoolOfFive() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":1,"fullName":"Alpha","patientStatus":null},
                  {"id":2,"fullName":"Beta","patientStatus":"MOV"},
                  {"id":3,"fullName":"Gamma","patientStatus":"CMP"},
                  {"id":4,"fullName":"Delta"},
                  {"id":5,"fullName":"Epsilon","patientStatus":"XYZ"}
                ]}
                """);
    }

    @Test
    void getPatientPool_slicesPages() {
        stubPoolOfFive();
        var first = service.getPatientPool(null, null,
                org.springframework.data.domain.PageRequest.of(0, 2));
        assertThat(first.getContent()).extracting(PatientDTO::getId)
                .containsExactly(1L, 2L);
        assertThat(first.getTotalElements()).isEqualTo(5L);
        assertThat(first.getTotalPages()).isEqualTo(3);
        var last = service.getPatientPool(null, null,
                org.springframework.data.domain.PageRequest.of(2, 2));
        assertThat(last.getContent()).extracting(PatientDTO::getId)
                .containsExactly(5L);
        var beyond = service.getPatientPool(null, null,
                org.springframework.data.domain.PageRequest.of(9, 2));
        assertThat(beyond.getContent()).isEmpty();
        assertThat(beyond.getTotalElements()).isEqualTo(5L);
    }

    @Test
    void getPatientPool_filtersByQueryAndExposedStatus() {
        stubPoolOfFive();
        var query = service.getPatientPool("alpha", null,
                org.springframework.data.domain.PageRequest.of(0, 20));
        assertThat(query.getContent()).extracting(PatientDTO::getId)
                .containsExactly(1L);
        var status = service.getPatientPool(null, "MOV",
                org.springframework.data.domain.PageRequest.of(0, 20));
        assertThat(status.getContent()).extracting(PatientDTO::getId)
                .containsExactly(2L);
    }

    @Test
    void getPatientPool_rejectsRetiredStatusFilters() {
        stubPoolOfFive();
        // Only the chips exposed by the pool toolbar are valid filters.
        for (String exposed : MisService.POOL_STATUS_FILTERS) {
            assertThatCode(() -> service.getPatientPool(null, exposed,
                    org.springframework.data.domain.PageRequest.of(0, 20)))
                    .doesNotThrowAnyException();
        }
        for (String retired : List.of("RES", "RET", "REP", "AWY", "CMP", "CLS", "CNC",
                "REJ", "DED", "XYZ", "treat")) {
            assertThatThrownBy(() -> service.getPatientPool(null, retired,
                    org.springframework.data.domain.PageRequest.of(0, 20)))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining(retired);
        }
    }

    @Test
    void getPatientPool_filtersLiveActiveCodePrg() {
        stubPatientList("""
                {"spiPatientProsthesCheck":[
                  {"id":1,"fullName":"Progress","patientStatus":"PRG"},
                  {"id":2,"fullName":"Moved","patientStatus":"MOV"},
                  {"id":3,"fullName":"Planned","patientStatus":"PLN"}
                ]}
                """);
        // Unfiltered pool returns every stay status (the «all patients» view).
        var all = service.getPatientPool(null, null,
                org.springframework.data.domain.PageRequest.of(0, 20));
        assertThat(all.getContent()).extracting(PatientDTO::getId)
                .containsExactly(1L, 2L, 3L);
        assertThat(all.getTotalElements()).isEqualTo(3L);
        // Exact status match isolates the live active code.
        var prg = service.getPatientPool(null, "PRG",
                org.springframework.data.domain.PageRequest.of(0, 20));
        assertThat(prg.getContent()).extracting(PatientDTO::getId)
                .containsExactly(1L);
    }

    @Test
    void getPatientPool_clampsSize() {
        stubPoolOfFive();
        var clamped = service.getPatientPool(null, null,
                org.springframework.data.domain.PageRequest.of(0, 5000));
        assertThat(clamped.getSize()).isEqualTo(100);
        assertThat(clamped.getContent()).hasSize(5);
    }

    // ---------------------- medicine parsing + tri-state ----------------------

    @Test
    void searchMedicineCatalog_mapsAll16Fields_withTolerantAliases() {
        stubMedicineList("""
                {"medicineItemKindDetails":[
                  {"itemKindID":101,"itemKindName":"Paracetamol 500 mg","medicineCategoryRef":3,
                   "medicinePtgCode":"PTG-1","itemKindCode":"CODE-1",
                   "itemKindATC":"N02B","itemKindUnit":"tablet",
                   "itemKindManufacturer":"Pfizer",
                   "itemKindIsDisabled":false,"itemKindEAN":"4820000000001",
                   "itemKindIsDivisible":true,"itemKindDLC":"2030-12-01",
                   "medicineCategoryID":12,"medicineCategoryName":"Analgesics",
                   "medicinePackageID":77,"medicinePackageName":"Blister 10"}
                ]}
                """);

        List<MedicineMisDTO> catalog = service.searchMedicineCatalog(null);
        assertThat(catalog).hasSize(1);
        MedicineMisDTO m = catalog.get(0);
        assertThat(m.getId()).isEqualTo(101L);
        assertThat(m.getName()).isEqualTo("Paracetamol 500 mg");
        assertThat(m.getCategoryRef()).isEqualTo(3);
        assertThat(m.getPtgCode()).isEqualTo("PTG-1");
        assertThat(m.getItemKindCode()).isEqualTo("CODE-1");
        assertThat(m.getItemKindAtc()).isEqualTo("N02B");
        assertThat(m.getItemKindUnit()).isEqualTo("tablet");
        assertThat(m.getItemKindManufacturer()).isEqualTo("Pfizer");
        assertThat(m.getItemKindIsDisabled()).isFalse();
        assertThat(m.getItemKindEan()).isEqualTo("4820000000001");
        assertThat(m.getItemKindIsDivisible()).isTrue();
        assertThat(m.getItemKindDlc()).isEqualTo("2030-12-01");
        assertThat(m.getMedicineCategoryId()).isEqualTo(12L);
        assertThat(m.getMedicineCategoryName()).isEqualTo("Analgesics");
        assertThat(m.getMedicinePackageId()).isEqualTo(77L);
        assertThat(m.getMedicinePackageName()).isEqualTo("Blister 10");
    }

    @Test
    void itemKindIsDisabled_isTriState_trueFalseOrUndefined() {
        stubMedicineList("""
                {"medicineItemKindDetails":[
                  {"itemKindID":1,"itemKindName":"Enabled","itemKindIsDisabled":false},
                  {"itemKindID":2,"itemKindName":"Disabled","itemKindIsDisabled":true},
                  {"itemKindID":3,"itemKindName":"Unknown"},
                  {"itemKindID":4,"itemKindName":"NullFlag","itemKindIsDisabled":null}
                ]}
                """);
        List<MedicineMisDTO> catalog = service.searchMedicineCatalog(null);
        assertThat(catalog).hasSize(4);
        assertThat(catalog.get(0).getItemKindIsDisabled()).isFalse();
        assertThat(catalog.get(1).getItemKindIsDisabled()).isTrue();
        assertThat(catalog.get(2).getItemKindIsDisabled()).isNull();
        assertThat(catalog.get(3).getItemKindIsDisabled()).isNull();
    }

    @Test
    void itemKindIsDisabled_acceptsNumberTextAndZeroToOneEncodings() {
        stubMedicineList("""
                {"medicineItemKindDetails":[
                  {"itemKindID":1,"itemKindName":"One","itemKindIsDisabled":1},
                  {"itemKindID":2,"itemKindName":"Zero","itemKindIsDisabled":0},
                  {"itemKindID":3,"itemKindName":"Yes","itemKindIsDisabled":"yes"},
                  {"itemKindID":4,"itemKindName":"No","itemKindIsDisabled":"N"},
                  {"itemKindID":5,"itemKindName":"Garbage","itemKindIsDisabled":"banana"}
                ]}
                """);
        List<MedicineMisDTO> catalog = service.searchMedicineCatalog(null);
        assertThat(catalog.get(0).getItemKindIsDisabled()).isTrue();
        assertThat(catalog.get(1).getItemKindIsDisabled()).isFalse();
        assertThat(catalog.get(2).getItemKindIsDisabled()).isTrue();
        assertThat(catalog.get(3).getItemKindIsDisabled()).isFalse();
        assertThat(catalog.get(4).getItemKindIsDisabled()).isNull();
    }

    @Test
    void searchMedicineCatalog_filtersByKeywordAndReturnsAllWhenBlank() {
        stubMedicineList("""
                {"medicineItemKindDetails":[
                  {"itemKindName":"Paracetamol"},
                  {"itemKindName":"Ibuprofen"},
                  {"itemKindName":"paracetamol syrup"}
                ]}
                """);
        assertThat(service.searchMedicineCatalog(null)).hasSize(3);
        assertThat(service.searchMedicineCatalog("  ")).hasSize(3);
        assertThat(service.searchMedicineCatalog("PARA")).hasSize(2);
        assertThat(service.searchMedicineCatalog("paracetamol")).hasSize(2);
        assertThat(service.searchMedicineCatalog("aspirin")).isEmpty();
    }

    @Test
    void searchMedicineCatalog_returnsEmpty_whenWrapperKeyAbsent() {
        when(client.callMethod(MisServiceImpl.SPI_MEDICINE_PROCEDURE))
                .thenReturn(json("{\"somethingElse\":[]}"));
        assertThat(service.searchMedicineCatalog(null)).isEmpty();
    }

    // ---------------------- document parsing ----------------------

    @Test
    void getPatientDocuments_parsesFields_andReturnsEmptyForNullId() {
        stubDocumentList("""
                {"spiDocumentUpperProsthesCheck":[
                  {"documentTemplateID":120,"documentName":"Prosthetic Order",
                   "patientDepartmentID":19,"documentUserLogin":"doctorn123",
                   "patientFullName":"Snihko Ivan Petrovych","age":45,
                   "productCode":"PR-26-0413","productName":"Upper limb prosthesis"}
                ]}
                """);
        List<DocumentMisDTO> docs = service.getPatientDocuments(900001L);
        assertThat(docs).hasSize(1);
        DocumentMisDTO d = docs.get(0);
        assertThat(d.getDocumentTemplateId()).isEqualTo(120L);
        assertThat(d.getDocumentName()).isEqualTo("Prosthetic Order");
        assertThat(d.getDocumentUserLogin()).isEqualTo("doctorn123");
        assertThat(d.getPatientFullName()).isEqualTo("Snihko Ivan Petrovych");
        assertThat(d.getAge()).isEqualTo(45);
        assertThat(d.getProductCode()).isEqualTo("PR-26-0413");
        assertThat(d.getProductName()).isEqualTo("Upper limb prosthesis");
    }

    @Test
    void readsLowerLimbRepairDocumentsSeparately() {
        when(client.callMethod("spiDocumentLowerRepProsthesCheck",
                new MisApiClient.Param("PatientID", "42"))).thenReturn(json("""
                {"spiDocumentLowerRepProsthesCheck":[{"patientId":42,"documentTemplateId":346,
                "documentId":17,"documentUrl":"https://mis.example/doc?x=1&y=2"}]}
                """));
        assertThat(service.getLowerLimbRepairDocuments(42L)).singleElement().satisfies(doc -> {
            assertThat(doc.getPatientId()).isEqualTo(42L);
            assertThat(doc.getDocumentTemplateId()).isEqualTo(346L);
            assertThat(doc.getDocumentUrl()).isEqualTo("https://mis.example/doc?x=1&y=2");
        });
    }

    @Test
    void getPatientDocuments_callsBothLimbProcedures_andCombinesTheirResults() {
        when(client.callMethod(eq(MisServiceImpl.SPI_UPPER_DOCUMENT_PROCEDURE),
                any(MisApiClient.Param.class)))
                .thenReturn(json("""
                        {"spiDocumentUpperProsthesCheck":[
                          {"documentTemplateId":120,"documentId":10}
                        ]}
                        """));
        when(client.callMethod(eq(MisServiceImpl.SPI_LOWER_DOCUMENT_PROCEDURE),
                any(MisApiClient.Param.class)))
                .thenReturn(json("""
                        {"spiDocumentLowerProsthesCheck":[
                          {"documentTemplateId":121,"documentId":11}
                        ]}
                        """));

        List<DocumentMisDTO> docs = service.getPatientDocuments(13373L);

        assertThat(docs).extracting(DocumentMisDTO::getDocumentTemplateId)
                .containsExactly(120L, 121L);
        verify(client).callMethod(eq(MisServiceImpl.SPI_UPPER_DOCUMENT_PROCEDURE),
                any(MisApiClient.Param.class));
        verify(client).callMethod(eq(MisServiceImpl.SPI_LOWER_DOCUMENT_PROCEDURE),
                any(MisApiClient.Param.class));
    }

    @Test
    void getPatientDocuments_parsesOrderNumber_andLeavesNullWhenAbsent() {
        stubDocumentList("""
                {"spiDocumentLowerProsthesCheck":[
                  {"documentTemplateID":121,"orderNumber":"BZ-2026-0042"},
                  {"documentTemplateID":121,"documentNumber":77123},
                  {"documentTemplateID":121}
                ]}
                """);
        List<DocumentMisDTO> docs = service.getPatientDocuments(900001L);
        assertThat(docs).hasSize(3);
        assertThat(docs.get(0).getOrderNumber()).isEqualTo("BZ-2026-0042");
        assertThat(docs.get(1).getOrderNumber()).isEqualTo("77123");
        assertThat(docs.get(2).getOrderNumber()).isNull();
    }

    @Test
    void getPatientDocuments_returnsEmpty_forNullPatientId() {
        assertThat(service.getPatientDocuments(null)).isEmpty();
        verifyNoInteractions(client);
    }

    @Test
    void getPatientDocuments_returnsEmpty_whenNoDocumentArray() {
        when(client.callMethod(eq(MisServiceImpl.SPI_UPPER_DOCUMENT_PROCEDURE), any(MisApiClient.Param.class)))
                .thenReturn(json("{\"otherKey\":[]}"));
        when(client.callMethod(eq(MisServiceImpl.SPI_LOWER_DOCUMENT_PROCEDURE), any(MisApiClient.Param.class)))
                .thenReturn(json("{\"otherKey\":[]}"));
        assertThat(service.getPatientDocuments(900001L)).isEmpty();
    }

    @Test
    void documentParsing_ignoresUnknownFields_andToleratesMissingValues() {
        stubDocumentList("""
                {"documentList":[{"documentTemplateID":121}]}
                """);
        List<DocumentMisDTO> docs = service.getPatientDocuments(900002L);
        assertThat(docs).hasSize(1);
        assertThat(docs.get(0).getDocumentTemplateId()).isEqualTo(121L);
        assertThat(docs.get(0).getDocumentName()).isNull();
        assertThat(docs.get(0).getPatientFullName()).isNull();
        assertThat(docs.get(0).getAge()).isNull();
        assertThat(docs.get(0).getDocumentCreationDate()).isNull();
    }

    @Test
    void parseDocumentList_handlesFlexibleDateTime_formats() {
        stubDocumentList("""
                {"documentList":[
                  {"documentCreationDate":"2026-01-15T08:30:00"},
                  {"documentCreationDate":"2026-01-15"},
                  {"documentCreationDate":"2026-01-15 08:30:00"}
                ]}
                """);
        List<DocumentMisDTO> docs = service.getPatientDocuments(900001L);
        assertThat(docs).hasSize(3);
        assertThat(docs.get(0).getDocumentCreationDate())
                .isEqualTo(LocalDateTime.of(2026, 1, 15, 8, 30, 0));
        assertThat(docs.get(1).getDocumentCreationDate())
                .isEqualTo(LocalDateTime.of(2026, 1, 15, 0, 0, 0));
        assertThat(docs.get(2).getDocumentCreationDate())
                .isEqualTo(LocalDateTime.of(2026, 1, 15, 8, 30, 0));
    }

    @Test
    void parseDocumentList_handlesMalformedDateTime_gracefully() {
        stubDocumentList("""
                {"documentList":[{"documentCreationDate":"not-a-date"}]}
                """);
        List<DocumentMisDTO> docs = service.getPatientDocuments(900001L);
        assertThat(docs).hasSize(1);
        assertThat(docs.get(0).getDocumentCreationDate()).isNull();
    }
}
