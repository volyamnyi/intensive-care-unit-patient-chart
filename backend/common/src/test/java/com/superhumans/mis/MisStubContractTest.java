package com.superhumans.mis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.superhumans.mis.dto.DocumentMisDTO;
import com.superhumans.mis.dto.MedicineMisDTO;
import com.superhumans.mis.dto.PatientDTO;
import com.superhumans.service.AuditService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Pins the MIS sidecar-stub fixtures ({@code tests/mis-stub/fixtures.json},
 * issue #297) against the production parsers in {@link MisServiceImpl}: every
 * fixture the stub serves must survive the exact mapping the backend applies,
 * so a green stub contract plus this test means E2E runs against faithful
 * data.
 *
 * <p>The transport is a Mockito double answering from the fixture file — no
 * Spring, no credentials, no network. The live HTTP layer is covered
 * separately by {@code MisRealHttpChainTest}; the stub's own wire behaviour
 * by {@code tests/mis-stub/stub-contract-test.cjs}.
 */
class MisStubContractTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private MisApiClient client;
    private MisServiceImpl service;

    @BeforeEach
    void setUp() {
        client = mock(MisApiClient.class);
        service = new MisServiceImpl(client, mock(AuditService.class), new SimpleMeterRegistry());
        JsonNode fixtures = loadFixtures();
        when(client.callMethod(MisServiceImpl.SPI_PATIENT_PROCEDURE))
                .thenReturn(wrap("spiPatientProsthesCheck", fixtures.get("patients")));
        when(client.callMethod(MisServiceImpl.SPI_MEDICINE_PROCEDURE))
                .thenReturn(wrap("medicineItemKindDetails", fixtures.get("medicines")));
        when(client.callMethod(
                        any(String.class), any(MisApiClient.Param.class)))
                .thenAnswer(invocation -> {
                    String procedure = invocation.getArgument(0);
                    MisApiClient.Param param = invocation.getArgument(1);
                    JsonNode docs = fixtures.get("documentsByPatientId").get(param.value());
                    ObjectNode envelope = mapper.createObjectNode();
                    long templateId = procedure.equals(MisServiceImpl.SPI_UPPER_DOCUMENT_PROCEDURE) ? 120L
                            : procedure.equals(MisServiceImpl.SPI_LOWER_REPAIR_PROCEDURE) ? 346L : 121L;
                    var filtered = mapper.createArrayNode();
                    if (docs != null && docs.isArray()) {
                        docs.forEach(doc -> {
                            if (doc.path("documentTemplateId").asLong() == templateId) filtered.add(doc);
                        });
                    }
                    envelope.set(procedure, filtered);
                    return envelope;
                });
    }

    @Test
    void lowerLimbRepairDocuments_parseTemplate346ForPatient13373() {
        List<DocumentMisDTO> docs = service.getLowerLimbRepairDocuments(13373L);
        assertThat(docs).hasSize(1);
        DocumentMisDTO doc = docs.get(0);
        assertThat(doc.getDocumentTemplateId()).isEqualTo(346L);
        assertThat(doc.getOrderNumber()).isEqualTo("РПН-26-13373-1538");
        assertThat(doc.getProductCode()).isEqualTo("06 24 09");
        assertThat(doc.getDocumentUrl()).contains("/doc/6003");
    }

    @Test
    void roster_parsesAllPatientsWithFourteenFields() {
        List<PatientDTO> patients = service.getAllPatients();

        assertThat(patients).hasSize(19);
        PatientDTO seed = byId(patients, 900001L);
        assertThat(seed.getFullName()).isEqualTo("Сніжко Іван Петрович");
        assertThat(seed.getDepartmentId()).isEqualTo(19L);
        assertThat(byId(patients, 900002L).getDepartmentId()).isEqualTo(19L);
        assertThat(byId(patients, 13373L).getDepartmentId()).isEqualTo(19L);
        assertThat(byId(patients, 10101L).getDepartmentId()).isEqualTo(37L);
        // Full 12-code stay-state dictionary (issue #341): live active code.
        assertThat(byId(patients, 10601L).getPatientStatus()).isEqualTo("PRG");
        assertThat(byId(patients, 10602L).getPatientStatus()).isEqualTo("PRG");
    }

    @Test
    void treatmentFilter_excludesTerminalStatusesButKeepsOtherDepartments() {
        List<PatientDTO> treated = service.getPatientsUnderTreatment();

        assertThat(treated).hasSize(13);
        assertThat(treated.stream().map(PatientDTO::getId))
                .doesNotContain(10401L, 10604L, 10605L, 10606L, 10607L, 10609L);
        assertThat(treated.stream().map(PatientDTO::getId)).contains(10501L, 10601L, 10602L);
    }

    @Test
    void catalog_parsesAllEntriesWithDisabledFlag() {
        List<MedicineMisDTO> catalog = service.searchMedicineCatalog(null);

        assertThat(catalog).hasSize(8);
        assertThat(catalog.stream().map(MedicineMisDTO::getName))
                .contains("Paracetamol 500 mg");
        assertThat(catalog.stream()
                        .filter(medicine -> Boolean.TRUE.equals(medicine.getItemKindIsDisabled())))
                .hasSize(1);
    }

    /**
     * #469: the medicine categories drive the second-nurse rule (#467/#468) -
     * category 7 mandates the 2P confirmation, every other KNOWN category
     * executes with a single nurse, an UNKNOWN category fails closed.
     */
    @Test
    void catalog_exposesTheMedicineCategoriesOfTheSecondNurseRule() {
        List<MedicineMisDTO> catalog = service.searchMedicineCatalog(null);

        assertThat(catalog.stream()
                        .filter(medicine -> Long.valueOf(7L).equals(medicine.getMedicineCategoryId())))
                .hasSize(1)
                .allSatisfy(medicine -> assertThat(medicine.getName()).isEqualTo("Амоксиклавін 250 mg"));

        MedicineMisDTO knownNon7 = catalog.stream()
                .filter(medicine -> "Німезид 100 mg".equals(medicine.getName()))
                .findFirst()
                .orElseThrow();
        assertThat(knownNon7.getMedicineCategoryId()).isEqualTo(5L);

        // The widely used fixture stays WITHOUT a category on purpose: an
        // unknown category must fail closed (the 2P confirmation stays
        // mandatory), so the existing specs keep proving that path.
        MedicineMisDTO paracetamol = catalog.stream()
                .filter(medicine -> "Paracetamol 500 mg".equals(medicine.getName()))
                .findFirst()
                .orElseThrow();
        assertThat(paracetamol.getMedicineCategoryId()).isNull();
    }

    @Test
    void catalog_filtersByKeywordCaseInsensitively() {
        assertThat(service.searchMedicineCatalog("paracetamol")).hasSize(1);
        assertThat(service.searchMedicineCatalog("  ")).hasSize(8);
        assertThat(service.searchMedicineCatalog("aspirin")).hasSize(1);
        assertThat(service.searchMedicineCatalog("амоксиклавін")).hasSize(1);
    }

    /**
     * #474: the MIS package name drives the blood-component row highlight. The
     * stub exposes exactly one such medicine and keeps the value EXACT - the
     * server snapshots it verbatim on the prescription item.
     */
    @Test
    void catalog_exposesExactlyOneBloodComponentPackage() {
        List<MedicineMisDTO> catalog = service.searchMedicineCatalog(null);

        assertThat(catalog.stream()
                        .filter(medicine -> "Компоненти та препарати крові"
                                .equals(medicine.getMedicinePackageName())))
                .hasSize(1)
                .allSatisfy(medicine -> assertThat(medicine.getName()).isEqualTo("Еритроцитарна маса"));

        MedicineMisDTO paracetamol = catalog.stream()
                .filter(medicine -> "Paracetamol 500 mg".equals(medicine.getName()))
                .findFirst()
                .orElseThrow();
        assertThat(paracetamol.getMedicinePackageName()).isNull();
    }

    @Test
    void documents_returnEligibleTemplatesWithStubUrlsFor13373() {
        List<DocumentMisDTO> docs = service.getPatientDocuments(13373L);

        assertThat(docs).hasSize(2);
        assertThat(docs.stream().map(DocumentMisDTO::getDocumentTemplateId))
                .containsExactlyInAnyOrder(120L, 121L);
        assertThat(docs).allSatisfy(
                doc -> assertThat(doc.getDocumentUrl()).contains("{STUB_BASE}/doc/"));
        assertThat(docs.stream().map(DocumentMisDTO::getPatientId))
                .containsExactly(13373L, 13373L);
    }

    @Test
    void documents_returnPrefillFieldsForSeedPatient900002() {
        List<DocumentMisDTO> docs = service.getPatientDocuments(900002L);

        assertThat(docs).hasSize(1);
        assertThat(docs.get(0).getDocumentTemplateId()).isEqualTo(121L);
        assertThat(docs.get(0).getPatientFullName()).isNotBlank();
        assertThat(docs.get(0).getOrderNumber()).isNotBlank();
    }

    /**
     * RCA-gap closure: the MIS stub previously had no {@code documentsByPatientId}
     * entry for the CMP patient 10605, so a CMP-focused check could not prove the
     * app serves documents for CMP patients. Stub now serves 120 + 121 for 10605
     * and this test pins the contract. The status is not used by the lookup chain
     * (RCA variant C — status-independence).
     */
    @Test
    void documents_return120And121ForCmpPatient10605() {
        List<DocumentMisDTO> docs = service.getPatientDocuments(10605L);

        assertThat(docs).hasSize(2);
        assertThat(docs.stream().map(DocumentMisDTO::getDocumentTemplateId))
                .containsExactlyInAnyOrder(120L, 121L);
        assertThat(docs).allSatisfy(
                doc -> assertThat(doc.getDocumentUrl()).contains("{STUB_BASE}/doc/"));
        assertThat(docs).allSatisfy(doc -> assertThat(doc.getPatientId()).isEqualTo(10605L));
    }

    @Test
    void documents_returnEmptyForPatientsWithoutDocuments() {
        assertThat(service.getPatientDocuments(10101L)).isEmpty();
        assertThat(service.getPatientDocuments(null)).isEmpty();
    }

    private static PatientDTO byId(List<PatientDTO> patients, long id) {
        return patients.stream()
                .filter(patient -> patient.getId() != null && patient.getId() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("no stub patient with id " + id));
    }

    private ObjectNode wrap(String key, JsonNode payload) {
        ObjectNode envelope = mapper.createObjectNode();
        envelope.set(key, payload);
        return envelope;
    }

    private JsonNode loadFixtures() {
        Path cwd = Path.of("").toAbsolutePath();
        Path dir = cwd;
        for (int i = 0; i < 5 && dir != null; i++) {
            Path candidate = dir.resolve("tests/mis-stub/fixtures.json");
            if (Files.isRegularFile(candidate)) {
                try {
                    return mapper.readTree(
                            Files.readString(candidate, StandardCharsets.UTF_8));
                } catch (Exception e) {
                    throw new IllegalStateException("cannot parse " + candidate, e);
                }
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException(
                "tests/mis-stub/fixtures.json not found above " + cwd + " (issue #297 must land first)");
    }
}
