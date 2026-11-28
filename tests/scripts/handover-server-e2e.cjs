/**
 * Opt-in real HTTP/session/role test on disposable LOCAL PostgreSQL only.
 * Requires fresh app JAR, PostgreSQL tools and a trust-auth test cluster on 127.0.0.1:55439.
 * Creates uniquely named scratch DBs; never reads real credentials, deploys, or deletes data.
 * All users/passwords/JWT secret are synthetic and generated in memory; never printed.
 */
const { spawn, spawnSync } = require('node:child_process');
const { randomUUID, randomBytes, randomInt, createHmac } = require('node:crypto');
const { createWriteStream } = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const root = path.resolve(__dirname, '../..');
const run = Date.now().toString();
const httpPort = randomInt(20000, 30000);
const stubPort = randomInt(30000, 40000);
const base = `http://127.0.0.1:${httpPort}/api`;
const secret = () => randomBytes(32).toString('hex');
const jwtSecret = secret();
const password = secret();
const env = { ...process.env, APP_LDAP_ENABLED: 'false', APP_SEED_DATA_ENABLED: 'true',
  APP_JWT_SECRET: jwtSecret, APP_MIS_API_BASE_URL: `http://127.0.0.1:${stubPort}`,
  APP_MIS_API_LOGIN: 'e2e-stub', APP_MIS_API_PASSWORD: 'e2e-stub', APP_MIS_API_INSTALLATION_GUID: 'e2e-stub',
  APP_MIS_API_TOKEN_PATH: '/token', APP_MIS_API_RUN_PATH: '/api/run', APP_HANDOVER_ENABLED: 'true',
  APP_HANDOVER_DATASOURCE_USERNAME: 'postgres', APP_HANDOVER_DATASOURCE_PASSWORD: secret(),
  SPRING_MAIL_HOST: '127.0.0.1', SPRING_MAIL_PORT: '1', SPRING_MAIL_USERNAME: '', SPRING_MAIL_PASSWORD: '',
  APP_DATASOURCE_POOL_MAX: '2', MIS_STUB_PORT: String(stubPort) };
for (let slot = 1; slot <= 9; slot++) {
  env[`APP_TEST_USERNAME${slot}`] = `synthetic_handover_${slot}`;
  env[`APP_TEST_PASSWORD${slot}`] = password;
  env[`APP_TEST_USERFULLNAME${slot}`] = `Synthetic Handover ${slot}`;
  env[`APP_TEST_USERROLE${slot}`] = ['DOCTOR', 'DOCTOR', 'NURSE', 'NURSE', 'HEAD_OF_DEPARTMENT',
    'ADMINISTRATOR', 'PROSTHETIST', 'PROSTHETIST', 'PROSTHETICS_ADMINISTRATOR'][slot - 1];
}
const dbs = {};
for (const module of ['core', 'icu', 'med', 'prosth', 'handover']) {
  const name = `it_handover_http_${run}_${module}`;
  const result = spawnSync('createdb.exe', ['-h', '127.0.0.1', '-p', '55439', '-U', 'postgres', name], { stdio: 'ignore' });
  assert.equal(result.status, 0, `Could not create disposable ${module} database`);
  dbs[module] = `jdbc:postgresql://127.0.0.1:55439/${name}`;
  if (module !== 'handover') {
    env[`APP_DATASOURCE_${module.toUpperCase()}_URL`] = dbs[module];
    env[`APP_DATASOURCE_${module.toUpperCase()}_USERNAME`] = 'postgres';
    env[`APP_DATASOURCE_${module.toUpperCase()}_PASSWORD`] = secret();
  }
}
const temp = process.env.LOCALAPPDATA
  ? path.join(process.env.LOCALAPPDATA, 'Temp', 'opencode') : require('node:os').tmpdir();
const output = createWriteStream(path.join(temp, `handover-http-server-${run}.log`));
const stub = spawn(process.execPath, [path.join(root, 'tests/mis-stub/server.cjs')], { env, stdio: 'ignore' });
const app = spawn('java', ['-jar', path.join(root, 'backend/app/target/app-1.0.0.jar'),
  `--server.port=${httpPort}`, '--server.address=127.0.0.1', '--server.ssl.enabled=false',
  '--spring.profiles.active=dev', `--app.handover.datasource.jdbc-url=${dbs.handover}`,
  '--app.prosthetics.brak-notification.enabled=false'], { env, stdio: ['ignore', 'pipe', 'pipe'] });
app.stdout.pipe(output); app.stderr.pipe(output);
function stopChild(child) {
  return new Promise(resolve => {
    if (child.exitCode !== null) return resolve();
    child.once('exit', resolve);
    if (process.platform === 'win32') {
      // Node's child.kill() does not reliably terminate the JVM tree on Windows.
      spawnSync('taskkill.exe', ['/PID', String(child.pid), '/T', '/F'], { stdio: 'ignore' });
    } else {
      child.kill();
    }
  });
}
let stopping;
function stop() {
  if (!stopping) stopping = Promise.all([stopChild(app), stopChild(stub)]).then(() => output.end());
  return stopping;
}
process.once('SIGINT', () => { void stop().then(() => process.exit(130)); });
process.once('SIGTERM', () => { void stop().then(() => process.exit(143)); });

async function call(cookie, method, endpoint, body) {
  const response = await fetch(base + endpoint, { method, signal: AbortSignal.timeout(15000), headers: {
    ...(cookie ? { cookie } : {}), ...(body ? { 'content-type': 'application/json' } : {}),
  }, ...(body ? { body: JSON.stringify(body) } : {}) });
  const text = await response.text();
  return { status: response.status, cookie: response.headers.get('set-cookie')?.split(';')[0],
    data: text ? JSON.parse(text) : null };
}
async function ok(cookie, method, endpoint, body, expected = 200) {
  const response = await call(cookie, method, endpoint, body);
  assert.equal(response.status, expected, `${method} ${endpoint}: ${response.data?.code || 'unexpected status'}`);
  return response.data;
}
async function raw(cookie, method, endpoint) {
  const response = await fetch(base + endpoint, { method, signal: AbortSignal.timeout(15000),
    headers: cookie ? { cookie } : {} });
  return { status: response.status, contentType: response.headers.get('content-type'),
    documentStatus: response.headers.get('x-handover-document-status'),
    bytes: Buffer.from(await response.arrayBuffer()) };
}
async function login(slot) {
  const response = await call(null, 'POST', '/auth/login', { login: env[`APP_TEST_USERNAME${slot}`], password });
  assert.equal(response.status, 200, `Synthetic slot ${slot} login`);
  assert.ok(response.cookie, 'Real httpOnly session cookie required');
  return { cookie: response.cookie, id: response.data.userId };
}
function command(current, overrides = {}) {
  return { requestKey: randomUUID(), expectedVersion: current.version, revision: current.revision,
    summary: 'Synthetic handover', noIssues: true, checklist: false, administrative: false,
    reason: '', ...overrides };
}
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
function expiredCookie(slot, userId) {
  const encode = value => Buffer.from(JSON.stringify(value)).toString('base64url');
  const now = Math.floor(Date.now() / 1000);
  const header = encode({ alg: 'HS256', typ: 'JWT' });
  const payload = encode({ sub: env[`APP_TEST_USERNAME${slot}`], jti: randomUUID(), role: 'DOCTOR',
    userId: String(userId), iat: now - 3600, exp: now - 60 });
  const signature = createHmac('sha256', jwtSecret).update(`${header}.${payload}`).digest('base64url');
  return `jwt=${header}.${payload}.${signature}`;
}
async function main() {
  let ready = false;
  for (let attempt = 0; attempt < 180; attempt++) {
    if (app.exitCode !== null) throw new Error('Synthetic backend exited; inspect local metadata/log privately');
    try { if ((await fetch(base + '/users/me', { signal: AbortSignal.timeout(2000) })).status === 401) { ready = true; break; } } catch {}
    await delay(1000);
  }
  assert.ok(ready, 'Synthetic backend readiness timeout');
  const outgoing = await login(1), incoming = await login(2), nurse = await login(3);
  const outsider = await login(4), hod = await login(5), admin = await login(6);
  const episodeId = 'a3333333-3333-3333-3333-333333333333';
  // Production seed intentionally has no department for this episode. Only the
  // disposable ICU database receives a synthetic department for this test.
  const syntheticDepartment = randomUUID();
  const seed = spawnSync('psql.exe', ['-h', '127.0.0.1', '-p', '55439', '-U', 'postgres',
    '-d', dbs.icu.split('/').at(-1), '-v', 'ON_ERROR_STOP=1', '-c',
    `UPDATE episodes SET department_id = '${syntheticDepartment}' WHERE id = '${episodeId}' AND department_id IS NULL`],
  { stdio: 'ignore' });
  assert.equal(seed.status, 0, 'Could not scope synthetic episode in disposable ICU database');
  const episode = await ok(outgoing.cookie, 'GET', `/episodes/${episodeId}`);
  const departmentId = episode.departmentId;
  assert.ok(departmentId, 'Synthetic seed episode department');
  for (const user of [outgoing, incoming]) await ok(admin.cookie, 'PUT',
    `/handovers/authority/departments/${departmentId}/members/${user.id}`,
    { requestKey: randomUUID(), expectedVersion: -1, active: true, managesAssignments: user === outgoing,
      reason: 'Synthetic HTTP test assignment' });
  const doctorOptions = await ok(outgoing.cookie, 'GET',
    `/handovers/departments/${departmentId}/doctors`);
  assert.deepEqual(doctorOptions.map(option => option.userId).sort((a, b) => a - b),
    [outgoing.id, incoming.id].sort((a, b) => a - b));
  assert.ok(doctorOptions.every(option => option.fullName && option.login));
  const episodeOptions = await ok(outgoing.cookie, 'GET',
    `/handovers/departments/${departmentId}/episodes`);
  assert.ok(episodeOptions.some(option => option.episodeId === episodeId),
    'Directory must list the scoped active episode');
  await ok(hod.cookie, 'GET', `/handovers/departments/${departmentId}/doctors`, undefined, 404);
  await ok(admin.cookie, 'GET', `/handovers/departments/${departmentId}/doctors`);
  const date = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Kyiv', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date());
  let state = await ok(outgoing.cookie, 'POST', '/handovers', {
    departmentId, incomingDate: date, outgoingDoctorId: outgoing.id, incomingDoctorId: incoming.id,
  });
  const id = state.id;
  await ok(nurse.cookie, 'GET', `/handovers/${id}`, undefined, 403);
  await ok(admin.cookie, 'GET', `/handovers/${id}`);
  await ok(outsider.cookie, 'GET', `/handovers/${id}`, undefined, 403);
  await ok(hod.cookie, 'GET', `/handovers/${id}`, undefined, 404);
  await ok(null, 'GET', `/handovers/${id}`, undefined, 401);
  const flag = { requestKey: randomUUID(), departmentId, expectedSourceVersion: 0,
    active: true, reason: 'Synthetic explicit PPR decision' };
  const first = await ok(outgoing.cookie, 'PUT', `/handovers/ppr/${episodeId}`, flag);
  const replay = await ok(outgoing.cookie, 'PUT', `/handovers/ppr/${episodeId}`, flag);
  assert.equal(first.id, replay.id);
  await ok(nurse.cookie, 'PUT', `/handovers/ppr/${episodeId}`, flag, 403);
  const cards = await ok(outgoing.cookie, 'GET', `/handovers/${id}/revisions/1/patients`);
  assert.equal(cards.length, 1, 'Explicit PPR automatically included exactly once');
  const beforeEdits = await ok(outgoing.cookie, 'GET', `/handovers/${id}`);
  const forbiddenEdit = { mutation: { requestKey: randomUUID(), expectedVersion: beforeEdits.handover.version,
    revision: beforeEdits.handover.revision }, episodeId, inclusionReason: 'PPR', content: { state: 'Synthetic' } };
  await ok(incoming.cookie, 'PUT', `/handovers/${id}/draft/patients`, forbiddenEdit, 403);
  await ok(nurse.cookie, 'PUT', `/handovers/${id}/draft/patients`, forbiddenEdit, 403);
  const unchanged = await ok(outgoing.cookie, 'GET', `/handovers/${id}`);
  assert.equal(unchanged.handover.status, 'DRAFT');
  assert.equal(unchanged.handover.version, beforeEdits.handover.version);
  assert.equal((await ok(outgoing.cookie, 'GET', `/handovers/${id}/revisions/1/patients`)).length, 1);
  await ok(outgoing.cookie, 'PUT', `/handovers/ppr/${episodeId}`,
    { ...flag, requestKey: randomUUID(), active: false }, 409);
  const foreign = randomUUID();
  await ok(outgoing.cookie, 'PUT', `/handovers/ppr/${episodeId}`,
    { ...flag, requestKey: randomUUID(), departmentId: foreign, expectedSourceVersion: 1 }, 404);
  const emptyDepartment = randomUUID();
  for (const user of [outgoing, incoming]) await ok(admin.cookie, 'PUT',
    `/handovers/authority/departments/${emptyDepartment}/members/${user.id}`,
    { requestKey: randomUUID(), expectedVersion: -1, active: true, managesAssignments: user === outgoing,
      reason: 'Synthetic empty-handover assignment' });
  let empty = await ok(outgoing.cookie, 'POST', '/handovers', {
    departmentId: emptyDepartment, incomingDate: date, outgoingDoctorId: outgoing.id,
    incomingDoctorId: incoming.id,
  });
  const emptyId = empty.id;
  empty = await ok(outgoing.cookie, 'PATCH', `/handovers/${emptyId}/draft`, command(empty));
  await ok(incoming.cookie, 'POST', `/handovers/${emptyId}/ready`, command(empty), 403);
  await ok(outgoing.cookie, 'POST', `/handovers/${emptyId}/ready`, command(empty), 503);
  assert.equal((await ok(outgoing.cookie, 'GET', `/handovers/${emptyId}`)).handover.version, empty.version);
  empty = await ok(outgoing.cookie, 'POST', `/handovers/${emptyId}/source/manual`, {
    mutation: { requestKey: randomUUID(), expectedVersion: empty.version, revision: empty.revision },
    reason: 'Synthetic source unavailable', provenance: 'Explicit synthetic manual review',
    complete: true,
  });
  empty = await ok(outgoing.cookie, 'POST', `/handovers/${emptyId}/ready`, command(empty));
  empty = await ok(outgoing.cookie, 'POST', `/handovers/${emptyId}/submit`, command(empty));
  const frozen = await ok(incoming.cookie, 'GET', `/handovers/${emptyId}/revisions/1`);
  assert.equal(frozen.confirmations.length, 1);
  await ok(outgoing.cookie, 'POST', `/handovers/${emptyId}/accept`,
    command(empty, { checklist: true }), 403);
  await ok(incoming.cookie, 'POST', `/handovers/${emptyId}/accept`,
    command(empty, { checklist: true }), 422);
  empty = await ok(incoming.cookie, 'POST', `/handovers/${emptyId}/source/acknowledge`, {
    requestKey: randomUUID(), expectedVersion: empty.version, revision: empty.revision,
  });
  const accept = command(empty, { checklist: true });
  const accepted = await ok(incoming.cookie, 'POST', `/handovers/${emptyId}/accept`, accept);
  assert.equal(accepted.status, 'COMPLETED');
  assert.deepEqual(await ok(incoming.cookie, 'POST', `/handovers/${emptyId}/accept`, accept), accepted);
  const finalRevision = await ok(incoming.cookie, 'GET', `/handovers/${emptyId}/revisions/1`);
  assert.equal(finalRevision.confirmations.length, 2);
  assert.notEqual(finalRevision.confirmations[0].actorId, finalRevision.confirmations[1].actorId);
  await ok(outgoing.cookie, 'PATCH', `/handovers/${emptyId}/draft`, command(accepted), 422);
  await ok(outsider.cookie, 'GET', `/handovers/${emptyId}`, undefined, 403);
  const returnDepartment = randomUUID();
  for (const user of [outgoing, incoming]) await ok(admin.cookie, 'PUT',
    `/handovers/authority/departments/${returnDepartment}/members/${user.id}`,
    { requestKey: randomUUID(), expectedVersion: -1, active: true, managesAssignments: user === outgoing,
      reason: 'Synthetic return-flow membership' });
  let returned = await ok(outgoing.cookie, 'POST', '/handovers', {
    departmentId: returnDepartment, incomingDate: date, outgoingDoctorId: outgoing.id,
    incomingDoctorId: incoming.id,
  });
  const returnId = returned.id;
  returned = await ok(outgoing.cookie, 'PATCH', `/handovers/${returnId}/draft`, command(returned));
  returned = await ok(outgoing.cookie, 'POST', `/handovers/${returnId}/source/manual`, {
    mutation: { requestKey: randomUUID(), expectedVersion: returned.version, revision: returned.revision },
    reason: 'Synthetic return-flow source unavailable', provenance: 'Explicit synthetic review', complete: true,
  });
  returned = await ok(outgoing.cookie, 'POST', `/handovers/${returnId}/ready`, command(returned));
  returned = await ok(outgoing.cookie, 'POST', `/handovers/${returnId}/submit`, command(returned));
  returned = await ok(incoming.cookie, 'POST', `/handovers/${returnId}/source/acknowledge`, {
    requestKey: randomUUID(), expectedVersion: returned.version, revision: returned.revision,
  });
  const firstRevision = await ok(incoming.cookie, 'GET', `/handovers/${returnId}/revisions/1`);
  assert.equal(firstRevision.confirmations.length, 1);
  returned = await ok(incoming.cookie, 'POST', `/handovers/${returnId}/return`,
    command(returned, { reason: 'Synthetic return requires correction' }));
  assert.equal(returned.revision, 2);
  assert.equal(returned.status, 'RETURNED');
  assert.equal((await ok(outgoing.cookie, 'GET', `/handovers/${returnId}/revisions/1`)).confirmations.length, 1);
  await ok(incoming.cookie, 'POST', `/handovers/${returnId}/accept`,
    command(returned, { checklist: true }), 422);
  await ok(outgoing.cookie, 'POST', `/handovers/${returnId}/ready`, command(returned), 503);
  returned = await ok(outgoing.cookie, 'POST', `/handovers/${returnId}/source/manual`, {
    mutation: { requestKey: randomUUID(), expectedVersion: returned.version, revision: returned.revision },
    reason: 'Synthetic second-revision source unavailable', provenance: 'New explicit synthetic review',
    complete: true,
  });
  returned = await ok(outgoing.cookie, 'POST', `/handovers/${returnId}/ready`, command(returned));
  returned = await ok(outgoing.cookie, 'POST', `/handovers/${returnId}/submit`, command(returned));
  await ok(incoming.cookie, 'POST', `/handovers/${returnId}/accept`,
    command(returned, { checklist: true }), 422);
  returned = await ok(incoming.cookie, 'POST', `/handovers/${returnId}/source/acknowledge`, {
    requestKey: randomUUID(), expectedVersion: returned.version, revision: returned.revision,
  });
  returned = await ok(incoming.cookie, 'POST', `/handovers/${returnId}/accept`,
    command(returned, { checklist: true }));
  assert.equal(returned.status, 'COMPLETED');
  assert.equal((await ok(incoming.cookie, 'GET', `/handovers/${returnId}/revisions/2`)).confirmations.length, 2);
  const noShowDepartment = randomUUID();
  for (const user of [outgoing, incoming, hod]) await ok(admin.cookie, 'PUT',
    `/handovers/authority/departments/${noShowDepartment}/members/${user.id}`,
    { requestKey: randomUUID(), expectedVersion: -1, active: true, managesAssignments: user === hod,
      reason: 'Synthetic no-show membership' });
  let noShow = await ok(hod.cookie, 'POST', '/handovers', {
    departmentId: noShowDepartment, incomingDate: date, outgoingDoctorId: outgoing.id,
    incomingDoctorId: incoming.id,
  });
  const noShowId = noShow.id;
  noShow = await ok(outgoing.cookie, 'PATCH', `/handovers/${noShowId}/draft`, command(noShow));
  noShow = await ok(outgoing.cookie, 'POST', `/handovers/${noShowId}/source/manual`, {
    mutation: { requestKey: randomUUID(), expectedVersion: noShow.version, revision: noShow.revision },
    reason: 'Synthetic no-show source unavailable', provenance: 'Explicit synthetic review', complete: true,
  });
  noShow = await ok(outgoing.cookie, 'POST', `/handovers/${noShowId}/ready`, command(noShow));
  noShow = await ok(outgoing.cookie, 'POST', `/handovers/${noShowId}/submit`, command(noShow));
  noShow = await ok(outgoing.cookie, 'POST', `/handovers/${noShowId}/exceptions`, {
    mutation: { requestKey: randomUUID(), expectedVersion: noShow.version, revision: noShow.revision },
    reason: 'Synthetic recipient absent', type: 'NO_SHOW',
  });
  assert.equal(noShow.status, 'AWAITING_ACCEPTANCE');
  await ok(incoming.cookie, 'POST', `/handovers/${noShowId}/accept`,
    command(noShow, { checklist: true }), 422);
  await ok(outgoing.cookie, 'POST', `/handovers/${noShowId}/recipient-assignments`, {
    mutation: { requestKey: randomUUID(), expectedVersion: noShow.version, revision: noShow.revision },
    doctorId: hod.id, reason: 'Synthetic unauthorized reassignment',
  }, 403);
  assert.equal((await ok(hod.cookie, 'GET', `/handovers/${noShowId}/exceptions`)).items.length, 1);
  noShow = await ok(hod.cookie, 'POST', `/handovers/${noShowId}/recipient-assignments`, {
    mutation: { requestKey: randomUUID(), expectedVersion: noShow.version, revision: noShow.revision },
    doctorId: hod.id, reason: 'Synthetic authorized reassignment',
  });
  const assigned = await ok(hod.cookie, 'GET', `/handovers/${noShowId}`);
  assert.equal(assigned.incomingDoctorId, hod.id);
  assert.equal(assigned.originalIncomingDoctorId, incoming.id);
  assert.equal(assigned.assignmentEpoch, 1);
  assert.equal(assigned.noShow, false);
  await ok(incoming.cookie, 'POST', `/handovers/${noShowId}/accept`,
    command(noShow, { checklist: true }), 403);
  await ok(hod.cookie, 'POST', `/handovers/${noShowId}/accept`,
    command(noShow, { checklist: true }), 422);
  noShow = await ok(hod.cookie, 'POST', `/handovers/${noShowId}/source/acknowledge`, {
    requestKey: randomUUID(), expectedVersion: noShow.version, revision: noShow.revision,
  });
  noShow = await ok(hod.cookie, 'POST', `/handovers/${noShowId}/accept`,
    command(noShow, { checklist: true }));
  assert.equal(noShow.status, 'COMPLETED');
  assert.equal((await ok(hod.cookie, 'GET', `/handovers/${noShowId}/revisions/1`)).confirmations.length, 2);
  await ok(incoming.cookie, 'POST', '/auth/logout');
  await ok(incoming.cookie, 'POST', `/handovers/${returnId}/accept`,
    command(returned, { checklist: true }), 401);
  const reauthenticated = await login(2);
  assert.equal((await ok(reauthenticated.cookie, 'GET', `/handovers/${returnId}`)).handover.status, 'COMPLETED');
  const expired = expiredCookie(2, incoming.id);
  await ok(expired, 'GET', `/handovers/${returnId}`, undefined, 401);
  await ok(expired, 'POST', `/handovers/${returnId}/accept`, command(returned, { checklist: true }), 401);
  assert.equal((await ok(reauthenticated.cookie, 'GET', `/handovers/${returnId}`)).handover.status, 'COMPLETED');
  assert.equal((await ok(reauthenticated.cookie, 'GET', `/handovers/${returnId}/revisions/2`)).confirmations.length, 2);
  const concurrentDepartment = randomUUID();
  for (const user of [outgoing, incoming, hod]) await ok(admin.cookie, 'PUT',
    `/handovers/authority/departments/${concurrentDepartment}/members/${user.id}`,
    { requestKey: randomUUID(), expectedVersion: -1, active: true, managesAssignments: true,
      reason: 'Synthetic concurrent-create membership' });
  const createBody = { departmentId: concurrentDepartment, incomingDate: date,
    outgoingDoctorId: outgoing.id, incomingDoctorId: incoming.id };
  const [attemptA, attemptB] = await Promise.all([
    call(outgoing.cookie, 'POST', '/handovers', createBody),
    call(hod.cookie, 'POST', '/handovers', createBody),
  ]);
  assert.deepEqual([attemptA.status, attemptB.status].sort((left, right) => left - right), [200, 409]);
  const winner = attemptA.status === 200 ? attemptA : attemptB;
  const conflict = attemptA.status === 409 ? attemptA : attemptB;
  assert.ok(winner.data.id, 'Exactly one concurrent create wins');
  assert.equal(conflict.data.code, 'VERSION_CONFLICT');
  assert.equal((await ok(outgoing.cookie, 'GET',
    `/handovers?departmentId=${concurrentDepartment}`)).total, 1);
  const materialDepartment = randomUUID();
  for (const user of [outgoing, incoming]) await ok(admin.cookie, 'PUT',
    `/handovers/authority/departments/${materialDepartment}/members/${user.id}`,
    { requestKey: randomUUID(), expectedVersion: -1, active: true, managesAssignments: user === outgoing,
      reason: 'Synthetic materiality membership' });
  let material = await ok(outgoing.cookie, 'POST', '/handovers', {
    departmentId: materialDepartment, incomingDate: date, outgoingDoctorId: outgoing.id,
    incomingDoctorId: incoming.id,
  });
  const materialId = material.id;
  material = await ok(outgoing.cookie, 'PATCH', `/handovers/${materialId}/draft`, command(material));
  material = await ok(outgoing.cookie, 'POST', `/handovers/${materialId}/source/manual`, {
    mutation: { requestKey: randomUUID(), expectedVersion: material.version, revision: material.revision },
    reason: 'Synthetic materiality source unavailable', provenance: 'Explicit synthetic review', complete: true,
  });
  material = await ok(outgoing.cookie, 'POST', `/handovers/${materialId}/ready`, command(material));
  material = await ok(outgoing.cookie, 'POST', `/handovers/${materialId}/submit`, command(material));
  await ok(outgoing.cookie, 'PUT', '/handovers/materiality-rules', {
    requestKey: randomUUID(), source: 'SYNTHETIC_HTTP', eventType: 'CHANGE_X',
    departmentId: materialDepartment, material: false,
    approvalReference: 'Synthetic owner decision: non-material technical change',
  }, 403);
  const nonMaterialRule = { requestKey: randomUUID(), source: 'SYNTHETIC_HTTP', eventType: 'CHANGE_X',
    departmentId: materialDepartment, material: false,
    approvalReference: 'Synthetic owner decision: non-material technical change' };
  const rule = await ok(admin.cookie, 'PUT', '/handovers/materiality-rules', nonMaterialRule);
  assert.equal(rule.material, false);
  assert.deepEqual(await ok(admin.cookie, 'PUT', '/handovers/materiality-rules', nonMaterialRule), rule);
  const rules = await ok(outgoing.cookie, 'GET',
    `/handovers/materiality-rules?departmentId=${materialDepartment}`);
  assert.equal(rules.length, 1);
  await ok(admin.cookie, 'PUT', '/handovers/materiality-rules', {
    requestKey: randomUUID(), source: 'SYNTHETIC_HTTP', eventType: 'CHANGE_Y',
    departmentId: materialDepartment, material: true,
    approvalReference: 'Synthetic owner decision: material clinical change',
  });
  async function sourceEvent(eventType, version) {
    return ok(outgoing.cookie, 'POST', '/handovers/source-events', {
      handoverId: materialId, source: 'SYNTHETIC_HTTP', eventKey: `${eventType}-${version}`,
      sourceEventId: `${eventType}-${version}`, eventVersion: version, eventType,
      eventTime: new Date().toISOString(), late: false, status: 'RECEIVED', payload: '{}',
    });
  }
  await sourceEvent('CHANGE_X', 1);
  assert.equal((await ok(outgoing.cookie, 'GET', `/handovers/${materialId}/source-changes`)).length, 0);
  await sourceEvent('CHANGE_Y', 2);
  const pending = await ok(outgoing.cookie, 'GET', `/handovers/${materialId}/source-changes`);
  assert.equal(pending.length, 1);
  assert.equal(pending[0].changeType, 'CHANGE_Y');
  const blockedAccept = await call(reauthenticated.cookie, 'POST', `/handovers/${materialId}/accept`,
    command(material, { checklist: true }));
  assert.equal(blockedAccept.status, 409);
  assert.equal(blockedAccept.data.code, 'HANDOVER_SOURCE_CHANGED');
  const unruled = await ok(outgoing.cookie, 'GET', `/handovers/${materialId}/statistics`);
  assert.equal(unruled.metrics.length, 8);
  const pprMetric = unruled.metrics.find(metric => metric.code === 'PPR_ACTIVE_EPISODES');
  assert.equal(pprMetric.status, 'LOCAL_MEASURED');
  for (const metric of unruled.metrics.filter(metric => metric.code !== 'PPR_ACTIVE_EPISODES')) {
    assert.equal(metric.value, null, `${metric.code} must not invent a numeric value`);
    assert.ok(['UNAVAILABLE', 'RULE_NOT_CONFIGURED'].includes(metric.status), metric.code);
  }
  const draftPdf = await raw(outgoing.cookie, 'POST',
    `/handovers/${materialId}/reports/draft-preview?revision=1`);
  assert.equal(draftPdf.status, 200);
  assert.equal(draftPdf.contentType, 'application/pdf');
  assert.equal(draftPdf.documentStatus, 'DRAFT_NOT_ACCEPTED');
  assert.equal(draftPdf.bytes.subarray(0, 4).toString('latin1'), '%PDF');
  const confirmedDraft = await raw(outgoing.cookie, 'POST',
    `/handovers/${emptyId}/reports/draft-preview?revision=1`);
  assert.equal(confirmedDraft.status, 409);
  const archived = await ok(outgoing.cookie, 'GET',
    `/handovers?departmentId=${materialDepartment}&status=AWAITING_ACCEPTANCE`);
  assert.equal(archived.total, 1);
  assert.equal(archived.items[0].status, 'AWAITING_ACCEPTANCE');
  assert.equal(archived.items[0].revision, 1);
  const audit = await ok(outgoing.cookie, 'GET', `/handovers/${materialId}/history`);
  assert.ok(audit.items.some(item => item.action === 'REPORT_DRAFT_PRINTED'),
    'Draft print must be visible in local audit history');
  assert.ok(audit.items.some(item => item.action === 'SUBMIT'));
  assert.equal(audit.items.filter(item => item.action === 'REPORT_GENERATED').length, 0);
  const attested = await ok(outgoing.cookie, 'POST', `/handovers/${materialId}/statistics/attestations`, {
    requestKey: randomUUID(), metricCode: 'DISCHARGES', value: 2, asOf: new Date().toISOString(),
    provenance: 'Synthetic verified ward journal', reason: 'Synthetic manual count',
  });
  assert.equal(attested.authorId, outgoing.id);
  const adminAttested = await ok(admin.cookie, 'POST', `/handovers/${materialId}/statistics/attestations`, {
    requestKey: randomUUID(), metricCode: 'DISCHARGES', value: 9, asOf: new Date().toISOString(),
    provenance: 'Synthetic administrator provenance', reason: 'Administrator acts without additional authority',
  });
  assert.equal(adminAttested.authorId, admin.id);
  const attestedSummary = await ok(outgoing.cookie, 'GET', `/handovers/${materialId}/statistics`);
  const discharge = attestedSummary.metrics.find(metric => metric.code === 'DISCHARGES');
  assert.equal(discharge.status, 'MANUAL_ATTESTED');
  assert.equal(discharge.value, 9);
  assert.equal(discharge.authorId, admin.id);
  assert.equal(discharge.provenance, 'Synthetic administrator provenance');
  const completedView = await ok(reauthenticated.cookie, 'GET', `/handovers/${emptyId}`);
  let amendment = await ok(outgoing.cookie, 'POST', `/handovers/${emptyId}/amendments`, {
    requestKey: randomUUID(), expectedHandoverVersion: completedView.handover.version,
    originalRevision: 1, content: 'Synthetic amendment content', reason: 'Synthetic amendment reason',
  });
  amendment = await ok(outgoing.cookie, 'POST',
    `/handovers/${emptyId}/amendments/${amendment.id}/submit`,
    { requestKey: randomUUID(), expectedVersion: amendment.version });
  amendment = await ok(reauthenticated.cookie, 'POST',
    `/handovers/${emptyId}/amendments/${amendment.id}/acknowledge`,
    { requestKey: randomUUID(), expectedVersion: amendment.version });
  assert.equal(amendment.status, 'ACKNOWLEDGED');
  const amendments = await ok(reauthenticated.cookie, 'GET', `/handovers/${emptyId}/amendments`);
  assert.equal(amendments.total, 1);
  assert.equal(amendments.items[0].authorId, outgoing.id);
  assert.equal(amendments.items[0].acknowledgedBy, incoming.id);
  const withAmendment = await ok(outgoing.cookie, 'POST', `/handovers/${emptyId}/reports`, {
    requestKey: randomUUID(), revision: 1, includedAmendments: [amendment.id],
  });
  assert.deepEqual(withAmendment.includedAmendments, [amendment.id]);
  console.log('PASS real cookie roles; PPR and denied edits; empty handover with two confirmations and replay; return/new revision; no-show, scoped reassignment, new recipient acknowledgment and completion; revoked and naturally expired cookie; concurrent create; explicit materiality rules; manual attested statistics with author/provenance; amendment create/submit/acknowledge and confirmed report; draft print DRAFT_NOT_ACCEPTED; archive true status.');
}
main().catch(error => { console.error(error.message); process.exitCode = 1; })
  .finally(async () => {
    await stop();
    console.log('Synthetic processes stopped; scratch databases retained for inspection. No production or real MIS/LDAP used.');
  });
