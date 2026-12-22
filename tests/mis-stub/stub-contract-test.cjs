/**
 * MIS-stub contract test (issue #297).
 *
 * Drives tests/mis-stub/server.cjs over real HTTP and asserts the live MIS
 * envelope contract that MisApiClient/MisAuthService/MisServiceImpl rely on
 * (reference: backend/.../integration/MisRealHttpChainTest.java):
 * form-encoded token call, {name, params[], installationId} procedure
 * envelopes, wrapper keys, PatientID param, Bearer auth, and served
 * document URLs for the DocumentUrlAvailability probe.
 *
 * Runner: `node --test tests/mis-stub/` (plain Node, no Playwright).
 * NOTE: the filename intentionally avoids the `.test.` infix so the
 * Playwright runner (testDir '.') never picks this file up; node --test
 * discovers it via the `*-test.cjs` pattern.
 */

'use strict';

const { describe, it, before, after } = require('node:test');
const assert = require('node:assert/strict');
const { createServer } = require('./server.cjs');

const LOGIN = 'e2e-stub';
const INSTALLATION_GUID = 'e2e-stub-guid';

let server;
let base;

async function postForm(path, fields) {
  const body = new URLSearchParams(fields).toString();
  return fetch(`${base}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body,
  });
}

async function runProcedure(name, params, token = 'e2e-stub-token') {
  return fetch(`${base}/api/run`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ name, params, installationId: INSTALLATION_GUID }),
  });
}

const loginParams = [{ name: 'Login', value: LOGIN }];

before(async () => {
  server = createServer({ port: 0 });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
});

after(async () => {
  await new Promise((resolve) => server.close(resolve));
});

describe('mis-stub health', () => {
  it('answers GET /health with 200 ok', async () => {
    const res = await fetch(`${base}/health`);
    assert.equal(res.status, 200);
    assert.equal((await res.json()).status, 'ok');
  });
});

describe('mis-stub token endpoint', () => {
  it('issues a bearer token for a well-formed password grant', async () => {
    const res = await postForm('/token', {
      grant_type: 'password',
      username: `${LOGIN}@@@${INSTALLATION_GUID}`,
      password: 'e2e-stub',
    });
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.token_type, 'Bearer');
    assert.ok(typeof body.access_token === 'string' && body.access_token.length > 0);
    assert.ok(Number(body.expires_in) > 0);
  });

  it('rejects a malformed grant with 400 and no secrets', async () => {
    const res = await postForm('/token', { grant_type: 'password', username: LOGIN });
    assert.equal(res.status, 400);
  });
});

describe('mis-stub patient procedure', () => {
  it('returns the roster wrapped under the procedure name', async () => {
    const res = await runProcedure('spiPatientProsthesCheck', loginParams);
    assert.equal(res.status, 200);
    const patients = (await res.json()).spiPatientProsthesCheck;
    assert.ok(Array.isArray(patients) && patients.length > 0);

    const byId = new Map(patients.map((p) => [p.id, p]));
    // Seed-joined prosthetics patients (mirror data-prosth.sql 900001/900002).
    assert.equal(byId.get(900001).departmentId, 19);
    assert.equal(byId.get(900001).fullName, 'Сніжко Іван Петрович');
    assert.equal(byId.get(900002).departmentId, 19);
    // Stub-only anchors.
    assert.equal(byId.get(13373).departmentId, 19);
    assert.equal(byId.get(10101).departmentId, 37);
    // Terminal stay status (excluded from treatment views by MisService).
    assert.equal(byId.get(10401).patientStatus, 'MOV');
    // Full 12-code stay-state dictionary (issue #341): live active code PRG
    // on both medication departments + one row per remaining code.
    assert.equal(byId.get(10601).patientStatus, 'PRG');
    assert.equal(byId.get(10601).departmentId, 19);
    assert.equal(byId.get(10602).patientStatus, 'PRG');
    assert.equal(byId.get(10602).departmentId, 37);
    assert.equal(byId.get(10603).patientStatus, 'AWY');
    assert.equal(byId.get(10604).patientStatus, 'CLS');
    assert.equal(byId.get(10605).patientStatus, 'CMP');
    assert.equal(byId.get(10606).patientStatus, 'CNC');
    assert.equal(byId.get(10607).patientStatus, 'DED');
    assert.equal(byId.get(10608).patientStatus, 'PLN');
    assert.equal(byId.get(10609).patientStatus, 'REJ');
    assert.equal(byId.get(10610).patientStatus, 'REP');
    assert.equal(byId.get(10611).patientStatus, 'RES');
    assert.equal(byId.get(10612).patientStatus, 'RET');
    // Non-prosthetics department (present in raw pool, ineligible).
    assert.equal(byId.get(10501).departmentId, 2);

    // Exact 14-field contract parsed by MisServiceImpl.parsePatientList.
    for (const p of patients) {
      for (const field of [
        'id', 'fullName', 'birthDate', 'sexCode', 'address', 'phone', 'email',
        'bloodGroup', 'rhFactor', 'departmentId', 'room', 'bed', 'doctorName',
        'patientStatus',
      ]) {
        assert.ok(p[field] !== undefined, `patient ${p.id} missing ${field}`);
      }
    }
  });
});

describe('mis-stub medicine procedure', () => {
  it('returns the catalog with one disabled entry', async () => {
    const res = await runProcedure('spiMedicineItemKindDetails', loginParams);
    assert.equal(res.status, 200);
    const catalog = (await res.json()).medicineItemKindDetails;
    assert.ok(Array.isArray(catalog) && catalog.length > 0);
    const names = catalog.map((m) => m.itemKindName);
    assert.ok(names.includes('Paracetamol 500 mg'));
    const disabled = catalog.filter((m) => m.itemKindIsDisabled === true);
    assert.equal(disabled.length, 1);
    const enabled = catalog.find(
      (m) => typeof m.itemKindName === 'string' && m.itemKindIsDisabled !== true,
    );
    assert.ok(enabled);
  });

  // #469: the medicine categories drive the second-nurse rule (#467/#468):
  // category 7 mandates the 2P confirmation, every other KNOWN category
  // executes with a single nurse and an UNKNOWN category fails closed.
  it('exposes exactly one category-7 medicine and one known non-7 medicine', async () => {
    const res = await runProcedure('spiMedicineItemKindDetails', loginParams);
    assert.equal(res.status, 200);
    const catalog = (await res.json()).medicineItemKindDetails;

    const category7 = catalog.filter((m) => m.medicineCategoryID === 7);
    assert.equal(category7.length, 1, 'exactly one medicine carries category 7');
    assert.equal(category7[0].itemKindName, 'Амоксиклавін 250 mg');

    const knownNon7 = catalog.find((m) => m.itemKindName === 'Німезид 100 mg');
    assert.ok(knownNon7, 'the stub exposes a medicine with a known non-7 category');
    assert.equal(knownNon7.medicineCategoryID, 5);
    assert.notEqual(knownNon7.medicineCategoryID, 7);

    // The widely used fixture stays WITHOUT a category on purpose: an unknown
    // category must fail closed (the 2P confirmation stays mandatory), so the
    // existing specs keep proving that path.
    const paracetamol = catalog.find((m) => m.itemKindName === 'Paracetamol 500 mg');
    assert.ok(paracetamol);
    assert.equal(paracetamol.medicineCategoryID, undefined);
  });

  // #474: the MIS package name drives the blood-component row highlight. The
  // stub exposes exactly one such medicine and keeps the value EXACT - the
  // server snapshots it verbatim on the prescription item.
  it('exposes exactly one blood-component package medicine with the exact name', async () => {
    const res = await runProcedure('spiMedicineItemKindDetails', loginParams);
    assert.equal(res.status, 200);
    const catalog = (await res.json()).medicineItemKindDetails;

    const bloodComponents = catalog.filter(
      (m) => m.medicinePackageName === 'Компоненти та препарати крові',
    );
    assert.equal(bloodComponents.length, 1, 'exactly one blood-component medicine');
    assert.equal(bloodComponents[0].itemKindName, 'Еритроцитарна маса');
    assert.equal(bloodComponents[0].medicinePackageID, 9);

    const withoutPackage = catalog.filter((m) => m.medicinePackageName === undefined);
    assert.ok(withoutPackage.length > 0, 'other medicines keep the package unknown');
  });
});

describe('mis-stub document procedure', () => {
  it('returns only upper-limb template 120 documents for patient 13373', async () => {
    const res = await runProcedure('spiDocumentUpperProsthesCheck', [
      { name: 'PatientID', value: '13373' },
      ...loginParams,
    ]);
    assert.equal(res.status, 200);
    const docs = (await res.json()).spiDocumentUpperProsthesCheck;
    assert.equal(docs.length, 1);
    assert.deepEqual(
      docs.map((d) => d.documentTemplateId).sort(),
      [120],
    );
    for (const d of docs) {
      assert.ok(String(d.documentUrl).startsWith(`${base}/doc/`), 'URL points at this stub');
      assert.equal(d.patientId, 13373);
    }
  });

  it('returns documents for seed patient 900002 (TP-LL-02 prefill)', async () => {
    const res = await runProcedure('spiDocumentLowerProsthesCheck', [
      { name: 'PatientID', value: '900002' },
      ...loginParams,
    ]);
    assert.equal(res.status, 200);
    const docs = (await res.json()).spiDocumentLowerProsthesCheck;
    assert.equal(docs.length, 1);
    assert.equal(docs[0].documentTemplateId, 121);
    assert.ok(docs[0].patientFullName);
    assert.ok(docs[0].orderNumber);
  });

  it('serves a separate lower-limb repair document for patient 900002', async () => {
    const res = await runProcedure('spiDocumentLowerRepProsthesCheck', [
      { name: 'PatientID', value: '900002' }, ...loginParams,
    ]);
    const docs = (await res.json()).spiDocumentLowerRepProsthesCheck;
    assert.deepEqual(docs.map(d => d.documentTemplateId), [346]);
    assert.equal(docs[0].orderNumber, 'РПН-26-900002-1538');
    assert.equal(docs[0].productCode, '06 24 09');
    assert.equal((await fetch(docs[0].documentUrl)).status, 200);
  });

  it('serves a lower-limb repair document alongside 120/121 docs for patient 13373', async () => {
    const res = await runProcedure('spiDocumentLowerRepProsthesCheck', [
      { name: 'PatientID', value: '13373' }, ...loginParams,
    ]);
    const docs = (await res.json()).spiDocumentLowerRepProsthesCheck;
    assert.deepEqual(docs.map(d => d.documentTemplateId), [346]);
    assert.equal(docs[0].patientId, 13373);
    assert.equal(docs[0].productCode, '06 24 09');
    assert.equal((await fetch(docs[0].documentUrl)).status, 200);
  });

  it('returns 120/121 documents for CMP patient 10605 (status independence)', async () => {
    const upper = await runProcedure('spiDocumentUpperProsthesCheck', [
      { name: 'PatientID', value: '10605' },
      ...loginParams,
    ]);
    const upperDocs = (await upper.json()).spiDocumentUpperProsthesCheck;
    assert.deepEqual(upperDocs.map((d) => d.documentTemplateId), [120]);
    for (const d of upperDocs) {
      assert.ok(String(d.documentUrl).startsWith(`${base}/doc/`), 'URL points at this stub');
      assert.equal(d.patientId, 10605);
    }

    const lower = await runProcedure('spiDocumentLowerProsthesCheck', [
      { name: 'PatientID', value: '10605' },
      ...loginParams,
    ]);
    const lowerDocs = (await lower.json()).spiDocumentLowerProsthesCheck;
    assert.deepEqual(lowerDocs.map((d) => d.documentTemplateId), [121]);
    for (const d of lowerDocs) {
      assert.ok(String(d.documentUrl).startsWith(`${base}/doc/`), 'URL points at this stub');
      assert.equal(d.patientId, 10605);
    }
  });

  it('returns an empty array for patients without documents', async () => {
    const res = await runProcedure('spiDocumentUpperProsthesCheck', [
      { name: 'PatientID', value: '10101' },
      ...loginParams,
    ]);
    assert.equal(res.status, 200);
    assert.deepEqual((await res.json()).spiDocumentUpperProsthesCheck, []);
  });
});

describe('mis-stub strictness (drift detection)', () => {
  it('rejects calls without bearer auth with 401', async () => {
    const res = await fetch(`${base}/api/run`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        name: 'spiPatientProsthesCheck',
        params: loginParams,
        installationId: INSTALLATION_GUID,
      }),
    });
    assert.equal(res.status, 401);
  });

  it('rejects unknown procedures with 400', async () => {
    const res = await runProcedure('spzIBSomeFutureProcedure', loginParams);
    assert.equal(res.status, 400);
  });

  it('rejects envelopes missing the Login param or installationId', async () => {
    const noLogin = await runProcedure('spiPatientProsthesCheck', []);
    assert.equal(noLogin.status, 400);
    const noInstall = await fetch(`${base}/api/run`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer e2e-stub-token' },
      body: JSON.stringify({ name: 'spiPatientProsthesCheck', params: loginParams }),
    });
    assert.equal(noInstall.status, 400);
  });
});

describe('mis-stub served documents', () => {
  it('serves known document URLs with 200 for GET and HEAD', async () => {
    const docsRes = await runProcedure('spiDocumentLowerProsthesCheck', [
      { name: 'PatientID', value: '13373' },
      ...loginParams,
    ]);
    const docs = (await docsRes.json()).spiDocumentLowerProsthesCheck;
    for (const d of docs) {
      assert.equal((await fetch(d.documentUrl)).status, 200);
      assert.equal((await fetch(d.documentUrl, { method: 'HEAD' })).status, 200);
    }
  });

  it('answers 404 for unknown document ids (real portal semantics)', async () => {
    assert.equal((await fetch(`${base}/doc/999999`)).status, 404);
  });
});
