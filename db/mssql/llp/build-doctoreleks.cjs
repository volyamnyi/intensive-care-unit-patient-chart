// Offline builder: no connection, no credentials. The output is one SSMS batch.
const fs = require('node:fs');
const path = require('node:path');
const { createHash } = require('node:crypto');
const read = name => fs.readFileSync(path.join(__dirname, name), 'utf8');
const hash = text => createHash('sha256').update(text).digest('hex');
const files = ['V001__baseline.sql', 'V002__transfer.sql'];
const scripts = files.map(read);
const manifest = scripts.map((text, i) => `${hash(text)}  ${files[i]}`).join('\n');
if (read('manifest.sha256').trim().replaceAll('\r\n', '\n') !== manifest)
  throw Error('Unexpected V001/V002 SHA-256. Check the original UTF-8 LF files.');

const render = text => text.replaceAll('$(ScriptDigest)', hash(scripts[0]))
  .replaceAll('$(TransferDigest)', hash(scripts[1]));
// Separate compilation scopes: V002 and verify reference objects created by V001.
const batch = text => `EXEC sys.sp_executesql N'${render(text).replaceAll("'", "''")}';`;
const sql = render(read('doctoreleks.template.sql'))
  .replace('-- @baseline', () => batch(scripts[0]))
  .replace('-- @transfer', () => batch(scripts[1]))
  .replace('-- @verify', () => batch(read('verify.sql')));
if (/\$\(|^GO\s*$|-- @(baseline|transfer|verify)/im.test(sql)
    || (sql.match(/^CREATE TABLE llp(?:_transfer)?\./gm) || []).length !== 17)
  throw Error('Incomplete SSMS package');
if (/\b(?:(?:CREATE|ALTER|DROP)\s+(?:LOGIN|USER|ROLE|SERVER\s+ROLE)|GRANT|DENY|REVOKE|EXEC(?:UTE)?\s+AS)\b/i.test(sql))
  throw Error('Account and permission management is outside the LLP schema package');
const output = path.join(__dirname, 'DoctorEleks.sql');
fs.writeFileSync(output, sql, 'utf8');
process.stdout.write(`${hash(sql)}  ${output}\n`);
