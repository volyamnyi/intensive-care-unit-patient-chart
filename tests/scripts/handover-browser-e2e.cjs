/**
 * Opt-in full-stack browser acceptance on local PostgreSQL and SQL Server LLPLab.
 * Requires a fresh app JAR, PostgreSQL tools and a trust-auth test cluster on 127.0.0.1:55439.
 * Creates uniquely named scratch DBs; never reads real credentials, deploys, or deletes data.
 * Export the three local APP_MIS_DB_* values from docker/mssql/.env before running.
 */
const { spawn, spawnSync } = require('node:child_process');
const { randomUUID, randomBytes, randomInt } = require('node:crypto');
const { createWriteStream } = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const root = path.resolve(__dirname, '../..');
const run = Date.now().toString();
const httpPort = randomInt(20000, 30000);
const webPort = randomInt(30000, 36000);
const stubPort = randomInt(36000, 42000);
const base = `http://127.0.0.1:${httpPort}/api`;
const web = `http://127.0.0.1:${webPort}`;
const password = randomBytes(24).toString('hex');
const jwtSecret = randomBytes(32).toString('hex');
const env = { ...process.env, APP_LDAP_ENABLED: 'false', APP_SEED_DATA_ENABLED: 'true',
  APP_JWT_SECRET: jwtSecret, APP_MIS_API_BASE_URL: `http://127.0.0.1:${stubPort}`,
  APP_MIS_API_LOGIN: 'e2e-stub', APP_MIS_API_PASSWORD: 'e2e-stub', APP_MIS_API_INSTALLATION_GUID: 'e2e-stub',
  APP_MIS_API_TOKEN_PATH: '/token', APP_MIS_API_RUN_PATH: '/api/run', APP_HANDOVER_ENABLED: 'true',
  APP_HANDOVER_DATASOURCE_USERNAME: 'postgres', APP_HANDOVER_DATASOURCE_PASSWORD: randomBytes(16).toString('hex'),
  SPRING_MAIL_HOST: '127.0.0.1', SPRING_MAIL_PORT: '1', SPRING_MAIL_USERNAME: '', SPRING_MAIL_PASSWORD: '',
  APP_DATASOURCE_POOL_MAX: '2', MIS_STUB_PORT: String(stubPort),
  APP_CORS_ALLOWED_ORIGINS: `http://127.0.0.1:${webPort},http://localhost:${webPort}`,
  VITE_API_PROXY_TARGET: `http://127.0.0.1:${httpPort}` };
for (let slot = 1; slot <= 9; slot++) {
  // "test" in the login activates the documented test-account duty-window bypass,
  // so the disposable full-stack run is deterministic outside 08:30-09:30 Kyiv.
  env[`APP_TEST_USERNAME${slot}`] = `synthetic_test_handover_${slot}`;
  env[`APP_TEST_PASSWORD${slot}`] = password;
  env[`APP_TEST_USERFULLNAME${slot}`] = `Synthetic Handover ${slot}`;
  env[`APP_TEST_USERROLE${slot}`] = ['DOCTOR', 'DOCTOR', 'NURSE', 'NURSE', 'HEAD_OF_DEPARTMENT',
    'ADMINISTRATOR', 'PROSTHETIST', 'PROSTHETIST', 'PROSTHETICS_ADMINISTRATOR'][slot - 1];
}
assert.ok(env.APP_MIS_DB_URL === 'jdbc:sqlserver://127.0.0.1:11433;databaseName=LLPLab;encrypt=true;trustServerCertificate=true'
  && env.APP_MIS_DB_USERNAME === 'llp_test' && env.APP_MIS_DB_PASSWORD,
  'Local LLPLab settings from docker/mssql/.env are required');
const dbs = {};
for (const module of ['core', 'icu', 'prosth', 'handover']) {
  const name = `it_handover_browser_${run}_${module}`;
  const result = spawnSync('createdb.exe', ['-h', '127.0.0.1', '-p', '55439', '-U', 'postgres', name], { stdio: 'ignore' });
  assert.equal(result.status, 0, `Could not create disposable ${module} database`);
  dbs[module] = `jdbc:postgresql://127.0.0.1:55439/${name}`;
  if (module !== 'handover') {
    env[`APP_DATASOURCE_${module.toUpperCase()}_URL`] = dbs[module];
    env[`APP_DATASOURCE_${module.toUpperCase()}_USERNAME`] = 'postgres';
    env[`APP_DATASOURCE_${module.toUpperCase()}_PASSWORD`] = randomBytes(16).toString('hex');
  }
}
const temp = process.env.LOCALAPPDATA
  ? path.join(process.env.LOCALAPPDATA, 'Temp', 'opencode') : require('node:os').tmpdir();
const output = createWriteStream(path.join(temp, `handover-browser-server-${run}.log`));
const stub = spawn(process.execPath, [path.join(root, 'tests/mis-stub/server.cjs')], { env, stdio: 'ignore' });
const app = spawn('java', ['-jar', path.join(root, 'backend/app/target/app-1.0.0.jar'),
  `--server.port=${httpPort}`, '--server.address=127.0.0.1', '--server.ssl.enabled=false',
  '--spring.profiles.active=dev', `--app.handover.datasource.jdbc-url=${dbs.handover}`,
  '--app.prosthetics.brak-notification.enabled=false'], { env, stdio: ['ignore', 'pipe', 'pipe'] });
app.stdout.pipe(output); app.stderr.pipe(output);
const vite = spawn('cmd.exe', ['/c', 'npm', 'run', 'dev', '--', '--host', '127.0.0.1',
  '--port', String(webPort), '--strictPort'], { cwd: path.join(root, 'frontend'), env, stdio: 'ignore' });
const children = [app, stub, vite];
function stopChild(child) {
  return new Promise(resolve => {
    if (child.exitCode !== null) return resolve();
    child.once('exit', resolve);
    if (process.platform === 'win32') {
      spawnSync('taskkill.exe', ['/PID', String(child.pid), '/T', '/F'], { stdio: 'ignore' });
    } else {
      child.kill();
    }
  });
}
let stopping;
function stop() {
  if (!stopping) stopping = Promise.all(children.map(stopChild)).then(() => output.end());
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
async function login(slot) {
  const response = await call(null, 'POST', '/auth/login', { login: env[`APP_TEST_USERNAME${slot}`], password });
  assert.equal(response.status, 200, `Synthetic slot ${slot} login`);
  assert.ok(response.cookie, 'Real httpOnly session cookie required');
  return { cookie: response.cookie, id: response.data.userId };
}
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
function command(current, overrides = {}) {
  return { requestKey: randomUUID(), expectedVersion: current.version, revision: current.revision,
    summary: 'Synthetic handover', noIssues: true, checklist: false, administrative: false,
    reason: '', ...overrides };
}
// The removed doctor-assignment API no longer exists; seed the disposable handover database directly.
function seedMember(departmentId, userId, manages) {
  const db = dbs.handover.split('/').at(-1);
  const result = spawnSync('psql.exe', ['-h', '127.0.0.1', '-p', '55439', '-U', 'postgres', '-d', db,
    '-v', 'ON_ERROR_STOP=1', '-c',
    `INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments, version) `
    + `VALUES ('${departmentId}', ${userId}, TRUE, ${manages}, 0) `
    + `ON CONFLICT (department_id, user_id) DO UPDATE SET active = TRUE, `
    + `manages_assignments = EXCLUDED.manages_assignments`], { stdio: 'ignore' });
  assert.equal(result.status, 0, 'Could not seed synthetic handover membership');
}
function seedDepartmentMapping(departmentId) {
  const db = dbs.handover.split('/').at(-1);
  const result = spawnSync('psql.exe', ['-h', '127.0.0.1', '-p', '55439', '-U', 'postgres', '-d', db,
    '-v', 'ON_ERROR_STOP=1', '-c',
    `INSERT INTO handover_departments (department_id, name, parent_name, mis_department_id, updated_at, updated_by) `
    + `VALUES ('${departmentId}', 'Synthetic handover department', NULL, 19, CURRENT_TIMESTAMP, 1) `
    + `ON CONFLICT (department_id) DO NOTHING`], { stdio: 'ignore' });
  assert.equal(result.status, 0, 'Could not seed synthetic handover department mapping');
}
function seedHandover(departmentId, date, outgoingId, incomingId) {
  const id = randomUUID();
  const db = dbs.handover.split('/').at(-1);
  const result = spawnSync('psql.exe', ['-h', '127.0.0.1', '-p', '55439', '-U', 'postgres', '-d', db,
    '-v', 'ON_ERROR_STOP=1', '-c',
    `INSERT INTO handover_days (department_id, incoming_date) VALUES ('${departmentId}', DATE '${date}') `
    + `ON CONFLICT DO NOTHING; `
    + `INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, `
    + `revision, version, status, created_at) VALUES ('${id}', '${departmentId}', DATE '${date}', `
    + `${outgoingId}, ${incomingId}, 1, 0, 'DRAFT', CURRENT_TIMESTAMP); `
    + `INSERT INTO handover_revisions (handover_id, revision) VALUES ('${id}', 1);`], { stdio: 'ignore' });
  assert.equal(result.status, 0, 'Could not seed synthetic handover');
  return { id, version: 0, revision: 1, status: 'DRAFT' };
}
async function main() {
  let ready = false;
  for (let attempt = 0; attempt < 180; attempt++) {
    if (app.exitCode !== null) throw new Error('Synthetic backend exited; inspect local metadata/log privately');
    try { if ((await fetch(base + '/users/me', { signal: AbortSignal.timeout(2000) })).status === 401) { ready = true; break; } } catch {}
    await delay(1000);
  }
  assert.ok(ready, 'Synthetic backend readiness timeout');
  const outgoing = await login(1), incoming = await login(2), admin = await login(6);
  const episodeId = 'a3333333-3333-3333-3333-333333333333';
  const syntheticDepartment = randomUUID();
  const seed = spawnSync('psql.exe', ['-h', '127.0.0.1', '-p', '55439', '-U', 'postgres',
    '-d', dbs.icu.split('/').at(-1), '-v', 'ON_ERROR_STOP=1', '-c',
    `UPDATE episodes SET department_id = '${syntheticDepartment}' WHERE id = '${episodeId}' AND department_id IS NULL`],
  { stdio: 'ignore' });
  assert.equal(seed.status, 0, 'Could not scope synthetic episode in disposable ICU database');
  const episode = await ok(outgoing.cookie, 'GET', `/episodes/${episodeId}`);
  const departmentId = episode.departmentId;
  assert.ok(departmentId, 'Synthetic seed episode department');
  for (const user of [outgoing, incoming]) seedMember(departmentId, user.id, user === outgoing);
  seedDepartmentMapping(departmentId);
  // DailyShift.containing uses the civil date on which the 09:00 Kyiv shift began.
  // Subtract a calendar day before 09:00, even across daylight-saving changes.
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Europe/Kyiv', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', hourCycle: 'h23',
  }).formatToParts(new Date());
  const { year, month, day, hour } = Object.fromEntries(parts.map(p => [p.type, Number(p.value)]));
  const date = new Date(Date.UTC(year, month - 1, day - (hour < 9 ? 1 : 0))).toISOString().slice(0, 10);
  let state = seedHandover(departmentId, date, outgoing.id, incoming.id);
  state = await ok(outgoing.cookie, 'PATCH', `/handovers/${state.id}/draft`,
    command(state, { summary: 'Synthetic full-stack browser handover' }));
  state = await ok(outgoing.cookie, 'POST', `/handovers/${state.id}/source/manual`, {
    mutation: { requestKey: randomUUID(), expectedVersion: state.version, revision: state.revision },
    reason: 'Synthetic source unavailable', provenance: 'Synthetic full-stack browser review', complete: true,
  });
  state = await ok(outgoing.cookie, 'POST', `/handovers/${state.id}/ready`, command(state));
  state = await ok(outgoing.cookie, 'POST', `/handovers/${state.id}/submit`, command(state));
  let webReady = false;
  for (let attempt = 0; attempt < 60; attempt++) {
    if (vite.exitCode !== null) throw new Error('Synthetic Vite exited; inspect local log privately');
    try { if ((await fetch(web + '/', { signal: AbortSignal.timeout(2000) })).status === 200) { webReady = true; break; } } catch {}
    await delay(1000);
  }
  assert.ok(webReady, 'Synthetic Vite readiness timeout');
  const proxyLogin = await fetch(web + '/api/auth/login', { method: 'POST', headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ login: env.APP_TEST_USERNAME2, password }) });
  assert.equal(proxyLogin.status, 200, 'Vite proxy must reach the synthetic backend with synthetic credentials');
  const cli = path.join(root, 'tests', 'node_modules', '@playwright', 'test', 'cli.js');
  const playwright = spawn(process.execPath, [cli, 'test', '--config=handover-fullstack.config.ts'], {
    cwd: path.join(root, 'tests'), stdio: 'inherit',
    env: { ...process.env, HANDOVER_E2E_BASE_URL: web, HANDOVER_E2E_DEPARTMENT: departmentId,
      HANDOVER_E2E_LOGIN: env.APP_TEST_USERNAME2, HANDOVER_E2E_PASSWORD: password,
      HANDOVER_E2E_ADMIN_LOGIN: env.APP_TEST_USERNAME6, HANDOVER_E2E_ADMIN_PASSWORD: password },
  });
  const exit = await new Promise(resolve => playwright.once('exit', resolve));
  assert.equal(exit, 0, 'Full-stack browser acceptance failed');
  console.log('PASS real browser: login, current handover load, personal source acknowledgement and acceptance against the real backend and disposable databases.');
}
main().catch(error => { console.error(error.message); process.exitCode = 1; })
  .finally(async () => {
    await stop();
    console.log('Synthetic processes stopped; scratch databases retained for inspection. No production or real MIS/LDAP used.');
  });