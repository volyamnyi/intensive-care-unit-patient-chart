// This tool can only administer the local Compose service via docker exec.
const fs = require('node:fs');
const crypto = require('node:crypto');
const { spawnSync } = require('node:child_process');
const { parseEnv } = require('node:util');
process.chdir(__dirname);
const read = file => fs.readFileSync(file, 'utf8');
const action = process.argv[2];
const template = read('.env.example');
const defaults = parseEnv(template);
const secret = () => 'LaB9!' + crypto.randomBytes(24).toString('hex');
if (action === 'setup') {
  fs.writeFileSync('.env', template.replace(/PASSWORD=$/gm, () => 'PASSWORD=' + secret()),
    { flag: 'wx', mode: 0o600 });
  process.exit(0);
}
const env = parseEnv(read('.env'));
if (env.APP_MIS_DB_URL !== defaults.APP_MIS_DB_URL || env.APP_MIS_DB_USERNAME !== 'llp_test'
    || ![env.MSSQL_SA_PASSWORD, env.APP_MIS_DB_PASSWORD].every(v => /^LaB9![a-f0-9]{48}$/.test(v))
    || env.MSSQL_SA_PASSWORD === env.APP_MIS_DB_PASSWORD) throw Error('Invalid lab configuration');
const childEnv = { ...process.env, MSSQL_SA_PASSWORD: env.MSSQL_SA_PASSWORD,
  LLP_FIXTURE_PASSWORD: env.LLP_FIXTURE_PASSWORD };
for (const key of Object.keys(childEnv)) {
  if (/^(APP_|COMPOSE_|DOCKER_HOST|DOCKER_CONTEXT)/i.test(key)) delete childEnv[key];
}
function compose(args, input) {
  const result = spawnSync('docker', ['--context', 'desktop-linux', 'compose', '-p', 'llp-lab',
    '-f', 'compose.yaml', ...args], { cwd: __dirname, env: childEnv, input, encoding: 'utf8' });
  if (result.status !== 0) {
    const message = (result.stderr + result.stdout).replaceAll(env.MSSQL_SA_PASSWORD, '[hidden]')
      .replaceAll(env.APP_MIS_DB_PASSWORD, '[hidden]');
    throw Error(message || 'Docker Desktop unavailable');
  }
  return result.stdout.trim();
}
function sql(text, db = 'LLPLab') {
  return compose(['exec', '-T', 'mssql', 'sh', '-c',
    'SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" /opt/mssql-tools18/bin/sqlcmd -b -C -x -h -1 -W -S localhost -U sa -d ' + db],
    'SET NOCOUNT ON;\n' + text + '\n');
}
function legacyImport(demo) {
  const guard = `IF DB_NAME() <> N'LLPLab' OR NOT EXISTS
    (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name='LLPLab' AND value=N'synthetic-v1')
    OR NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=4)
    OR USER_ID('llp_test') IS NULL THROW 52101,'Expected initialized LLPLab v4',1;`;
  if (sql(guard + " SELECT IIF(OBJECT_ID(N'llp_import.legacy_sheet','U') IS NULL,1,0)") === '1')
    sql(guard + '\n' + read('../../tools/llp-legacy-import/install.sql'));
  sql(guard + '\n' + read('legacy-source.sql'));
  sql(guard + '\n' + read('../../tools/llp-legacy-import/route-review.sql'));
  sql(guard + '\n' + read('../../tools/llp-legacy-import/revisions.sql'));
  sql(guard + '\n' + read('../../tools/llp-legacy-import/in-place.sql'));
  if (demo) sql(guard + '\n' + read('legacy-demo.sql'));
  process.stdout.write('LLPLab legacy import ready' + (demo ? ' (demo sheet 900001, patient 10101)' : '') + '\n');
}
if (action === 'legacy-demo' || action === 'legacy-init') {
  legacyImport(action === 'legacy-demo');
} else if (action === 'up') {
  if (process.env.ACCEPT_EULA !== 'Y') throw Error('Confirm EULA before launch');
  process.stdout.write(compose(['up', '-d', '--wait', 'mssql']) + '\n');
} else if (action === 'source') {
  if (!/^LaB9![a-f0-9]{48}$/.test(env.LLP_FIXTURE_PASSWORD)) throw Error('Missing lab fixture password');
  process.stdout.write(compose(['up', '-d', '--wait', 'source']) + '\n');
  // Default-profile smoke tests also need independent, disposable module databases.
  for (const db of ['core', 'icu', 'prosth']) {
    compose(['exec', '-T', 'source', 'psql', '-X', '-v', 'ON_ERROR_STOP=1',
      '-U', 'llp_fixture', '-d', 'llp_fixture'],
    `SELECT 'CREATE DATABASE lab_${db}' WHERE NOT EXISTS
        (SELECT FROM pg_database WHERE datname='lab_${db}')\\gexec\n`);
  }
} else if (action === 'init' || action === 'verify' || action === 'e2e') {
  const root = '../../db/mssql/llp/';
  const packages = ['V001__baseline.sql', 'V002__transfer.sql', 'V003__medicine_method.sql', 'V004__category.sql'];
  const manifest = new Map(read(root + 'manifest.sha256').trim().split(/\r?\n/).map(line => {
    const match = /^([a-f0-9]{64})  (\S+)$/.exec(line);
    if (!match) throw Error('Invalid lab manifest');
    return [match[2], match[1]];
  }));
  if (manifest.size !== packages.length) throw Error('Unexpected lab manifest');
  const scripts = new Map();
  for (const name of packages) {
    const text = read(root + name);
    const digest = crypto.createHash('sha256').update(text).digest('hex');
    if (manifest.get(name) !== digest) throw Error('Digest mismatch');
    scripts.set(name, text);
  }
  const baseline = manifest.get('V001__baseline.sql');
  const transfer = manifest.get('V002__transfer.sql');
  const render = text => text.replaceAll('$(ScriptDigest)', baseline)
    .replaceAll('$(TransferDigest)', transfer)
    .replaceAll('$(MethodDigest)', manifest.get('V003__medicine_method.sql'))
    .replaceAll('$(CategoryDigest)', manifest.get('V004__category.sql'));
  if (action === 'init') {
    sql(`IF DB_ID('LLPLab') IS NULL
    BEGIN
      EXEC('CREATE DATABASE LLPLab');
      EXEC LLPLab.sys.sp_addextendedproperty @name=N'LLPLab', @value=N'synthetic-v1';
    END`, 'master');
  }
  if (sql("SELECT value FROM sys.extended_properties WHERE class=0 AND name='LLPLab'") !== 'synthetic-v1')
    throw Error('Missing lab marker');
  if (action === 'init' && sql("SELECT IIF(SCHEMA_ID('llp') IS NULL,1,0)") === '1')
    sql(render(scripts.get('V001__baseline.sql')));
  if (action === 'init' && sql("SELECT IIF(SCHEMA_ID('llp_transfer') IS NULL,1,0)") === '1')
    sql(render(scripts.get('V002__transfer.sql')));
  if (action === 'init' && sql("SELECT MAX(schema_version) FROM llp.schema_history") === '2')
    sql(render(scripts.get('V003__medicine_method.sql')));
  if (action === 'init' && sql("SELECT MAX(schema_version) FROM llp.schema_history") === '3')
    sql(render(scripts.get('V004__category.sql')));
  sql(render(read(root + 'verify-category.sql')));
  process.stdout.write(sql(render(read(root + 'verify.sql'))) + '\n');
  if (action === 'verify') process.stdout.write(sql(read('test-method.sql')) + '\n');
  if (action === 'e2e') {
    if (process.env.SPRING_PROFILES_ACTIVE !== 'llp-mssql-lab')
      throw Error('Use test.ps1 -E2E');
    const guard = `IF DB_NAME()<>'LLPLab' OR NOT EXISTS (SELECT 1 FROM sys.extended_properties
      WHERE class=0 AND name='LLPLab' AND value=N'synthetic-v1') THROW 51020,'Not a lab',1;`;
    const empty = read('../../tools/llp-transfer/src/test/resources/target-clean.sql');
    const tables = [...empty.matchAll(/^DELETE FROM (llp(?:_transfer)?\.\w+);/gm)].map(m => m[1]);
    if (tables.length !== 16) throw Error('Check fixture inventory');
    sql(guard + tables.map(t => `IF EXISTS(SELECT 1 FROM ${t}) THROW 51021,'Lab must be empty',1;`).join('\n'));
    const result = spawnSync(process.execPath,
      ['node_modules/@playwright/test/cli.js', 'test', '-c', 'llp-lab.config.ts'],
      { cwd: '../../tests', stdio: 'inherit' });
    try {
      if (result.status === 0) {
        sql(`${guard}
          IF NOT EXISTS (SELECT 1 FROM llp.prescription_executions WHERE requires_2p_auth=1
            AND second_person_id<>executed_by) THROW 51022,'Missing witnessed execution',1;
          IF NOT EXISTS (SELECT 1 FROM llp.prescription_executions WHERE requires_2p_auth=0
            AND second_person_id IS NULL) THROW 51023,'Missing single execution',1;
          IF NOT EXISTS (SELECT 1 FROM llp.vital_sign_entries WHERE pulse=79)
            THROW 51024,'Missing vital',1;
          IF NOT EXISTS (SELECT 1 FROM llp.audit_outbox WHERE relay_status='DELIVERED')
            THROW 51025,'Missing audit delivery',1;`);
        process.stdout.write('MSSQL: dual/single executions, vital and audit delivery verified\n');
      } else process.exitCode = 1;
    } finally {
      sql(`${guard}
        IF EXISTS (SELECT 1 FROM llp_transfer.transfer_run) OR EXISTS
           (SELECT 1 FROM llp.prescription_lists WHERE patient_id NOT IN (10101,10102))
          THROW 51026,'Unexpected lab data; refusing cleanup',1;
        BEGIN TRAN;
        ${empty}
        COMMIT;`);
    }
  }
  if (action === 'init') sql(`SET XACT_ABORT ON;
    BEGIN TRAN;
    IF SUSER_ID('llp_test') IS NULL CREATE LOGIN llp_test WITH PASSWORD='${env.APP_MIS_DB_PASSWORD}';
    IF USER_ID('llp_test') IS NULL CREATE USER llp_test FOR LOGIN llp_test WITH DEFAULT_SCHEMA=llp;
    GRANT SELECT, INSERT, UPDATE, DELETE ON SCHEMA::llp TO llp_test;
    GRANT SELECT, INSERT, UPDATE, DELETE ON SCHEMA::llp_transfer TO llp_test;
    DENY INSERT, UPDATE, DELETE ON llp.schema_history TO llp_test;
    COMMIT;`);
  if (action === 'init') legacyImport(false);
} else throw Error('Expected setup, up, source, init, legacy-init, legacy-demo or verify');
