/* CS2-Box offline validator CLI — zero-dependency config checker for AI
 * agents and CI. Mirrors the web editor's checks exactly (it loads the same
 * data.js + snbt.js + i18n.js + model.js + validator.js sources), so a passing
 * CLI run means the editor and the in-game loader accept the files too.
 *
 * Runs standalone from a repo checkout (self-loads ../js/), and build.mjs
 * ships a self-contained bundle to dist/cli/csgo-box-validate.mjs so agents
 * can fetch a single file from the Pages site.
 *
 * Usage:
 *   node csgo-box-validate.mjs <box.json> [more.json ...]
 *        [--prices _prices.json] [--version <key>] [--lang zh|en] [--json]
 * Exit codes: 0 valid · 1 issues found · 2 usage / IO error.
 *
 * When run directly as the bundled file, the sources above (assembled by
 * build.mjs) already define the globals; the loader below only fires for a
 * raw repo checkout.
 */
if (!globalThis.CSBDATA || !globalThis.CSBoxEdit) {
  const { readFileSync } = await import('node:fs');
  const { fileURLToPath } = await import('node:url');
  const { dirname, join } = await import('node:path');
  const here = dirname(fileURLToPath(import.meta.url));
  const load = (rel) => (0, eval)(readFileSync(join(here, rel), 'utf8'));
  globalThis.window = globalThis;
  // i18n.setLang() writes document.documentElement.lang — a stub is enough
  globalThis.document = { documentElement: {} };
  load('../js/data.js');
  load('../js/snbt.js');
  load('../js/i18n.js');
  load('../js/model.js');
  load('../js/validator.js');
}

const NS = globalThis.CSBoxEdit;
const DATA = globalThis.CSBDATA;
const I18N = globalThis.CSBI18N;

const VERSION_KEYS = DATA.versions.map((v) => v.key);
const DEFAULT_VERSION = VERSION_KEYS.find((k) => k === '26.1.2') || VERSION_KEYS[0];
const HELP = [
  'CS2-Box offline validator — checks box JSON + _prices.json with the same',
  'rules the web editor and the in-game loader use.',
  '',
  'Usage:',
  '  node csgo-box-validate.mjs <box.json> [more.json ...] [options]',
  '',
  'Options:',
  '  --prices <file>      Price table (default: _prices.json next to the first box file)',
  '  --version <key>      Game version key (default: ' + DEFAULT_VERSION + ')',
  '  --lang <zh|en>       Message language (default: zh)',
  '  --json               Machine-readable output on stdout',
  '  --list-versions      Print valid --version keys and exit',
  '  --schema             Compact field reference (box / item entries / prices) and exit',
  '  --catalog            Baked common item / entity / key id suggestions and exit',
  '  --from-jar <file>    List GunId/AmmoId/AttachmentId from an installed TACZ-style',
  '                       mod jar (reads the zip central directory, no extraction)',
  '  --help               This help',
  '',
  'Exit codes: 0 valid, 1 issues found, 2 usage / IO error.',
].join('\n');

function parseArgs(argv) {
  const opts = { files: [], prices: null, version: DEFAULT_VERSION, lang: 'zh', json: false, help: false, listVersions: false, schema: false, catalog: false, fromJar: null };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--help' || a === '-h') opts.help = true;
    else if (a === '--json') opts.json = true;
    else if (a === '--list-versions') opts.listVersions = true;
    else if (a === '--schema') opts.schema = true;
    else if (a === '--catalog') opts.catalog = true;
    else if (a === '--from-jar') opts.fromJar = argv[++i];
    else if (a === '--prices') opts.prices = argv[++i];
    else if (a === '--version') opts.version = argv[++i];
    else if (a === '--lang') opts.lang = argv[++i];
    else if (a.startsWith('--')) { fail('unknown option: ' + a); }
    else opts.files.push(a);
  }
  return opts;
}

function fail(msg) {
  console.error(msg);
  console.error('Try --help.');
  process.exit(2);
}

function readJson(file, what) {
  let text;
  try {
    text = readFs(file);
  } catch (e) {
    fail('cannot read ' + what + " '" + file + "': " + e.message);
  }
  try {
    return JSON.parse(text);
  } catch (e) {
    fail(what + " '" + file + "' is not valid JSON: " + e.message);
  }
}

import { readFileSync as readFs, existsSync, statSync } from 'node:fs';
import { dirname, join, basename } from 'node:path';

/* --------- info commands (token-saving: offline answers, no fetching) --------- */

function printIdList(ids) {
  // compact wrapped id lines — no per-id prose, agents only need the tokens
  let line = '';
  for (const id of ids) {
    if (line.length && line.length + id.length + 1 > 96) { console.log(line); line = ''; }
    line += (line ? '  ' : '') + id;
  }
  if (line) console.log(line);
}

function printCatalog() {
  console.log('Baked catalog — common ids the editor suggests (bare ids = minecraft:).');
  console.log('Mod-specific ids (guns etc.) are NOT here: use --from-jar <mod.jar>.');
  const items = (DATA.itemSuggestions || []).map((s) => (s.id.includes(':') ? s.id : 'minecraft:' + s.id)
    + (s.zh ? '  ' + s.zh : ''));
  const entities = (DATA.entitySuggestions || []).map((s) => (s.id.includes(':') ? s.id : 'minecraft:' + s.id)
    + (s.zh ? '  ' + s.zh : ''));
  const keys = (DATA.keySuggestions || []).map((s) => s.id + (s.zh ? '  ' + s.zh : ''));
  console.log('\nitems (' + items.length + ') — full line: id + display name:');
  for (const l of items) console.log('  ' + l);
  console.log('\nentity ids (' + entities.length + '):');
  printIdList(entities);
  console.log('\nkey ids (' + keys.length + '):');
  printIdList(keys);
}

function schemaTypeOf(def) {
  if (!def) return '?';
  if (def.type) return Array.isArray(def.type) ? def.type.join('|') : def.type;
  if (def.oneOf) return def.oneOf.map((o) => o.type || '?').join('|');
  if (def.enum) return 'enum: ' + def.enum.join('/');
  return '?';
}

function printFieldTable(title, props) {
  if (!props) return;
  console.log('\n== ' + title + ' ==');
  for (const [name, def] of Object.entries(props)) {
    const desc = ((def.description || '').replace(/\s+/g, ' ')).slice(0, 120);
    console.log('  ' + name + '  [' + schemaTypeOf(def) + ']' + (desc ? '  ' + desc : ''));
  }
}

function printSchemaSummary() {
  const box = DATA.schemas.box || {};
  console.log('CS2-Box schema summary (authoritative; full JSON in the repo docs/box-schema/).');
  printFieldTable('box top-level fields (all optional unless noted)', box.properties);
  // gradeN/$refs point at #/$defs/{grade,tier,item} — the item entry def is baked there
  const defs = box.$defs || {};
  const itemProps = (defs.item && defs.item.properties)
    || (((defs.grade || {}).items || {}).properties)
    || null;
  printFieldTable('item entry fields (gradeN / grades[].items elements)', itemProps);
  const prices = DATA.schemas.prices || {};
  console.log('\n== prices (_prices.json) ==');
  console.log('  ' + ((prices.description || '').replace(/\s+/g, ' ')).slice(0, 700));
}

function printFromJar(file) {
  let buf;
  try {
    buf = readFs(file);
  } catch (e) {
    fail("cannot read jar '" + file + "': " + e.message);
  }
  // locate the end-of-central-directory record (scan tail; zip comments are tiny)
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65558); i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) fail("'" + file + "' is not a zip/jar (no EOCD record)");
  const count = buf.readUInt16LE(eocd + 10);
  let ptr = buf.readUInt32LE(eocd + 16);
  // index names look like assets/<...>/data/<ns>/index/<guns|ammo|attachments>/<id>.json
  const re = /\/index\/(guns|ammo|attachments)\/([A-Za-z0-9_.-]+)\.json$/;
  const nsRe = /data\/([A-Za-z0-9_.-]+)$/;
  const buckets = { guns: new Map(), ammo: new Map(), attachments: new Map() };
  for (let n = 0; n < count && ptr + 46 <= buf.length; n++) {
    if (buf.readUInt32LE(ptr) !== 0x02014b50) break;
    const nameLen = buf.readUInt16LE(ptr + 28);
    const extraLen = buf.readUInt16LE(ptr + 30);
    const cmtLen = buf.readUInt16LE(ptr + 32);
    const name = buf.toString('utf8', ptr + 46, ptr + 46 + nameLen);
    const m = re.exec(name);
    if (m) {
      const nsM = nsRe.exec(name.slice(0, m.index));
      const ns = nsM ? nsM[1] : 'tacz';
      buckets[m[1]].set(ns + ':' + m[2], true);
    }
    ptr += 46 + nameLen + extraLen + cmtLen;
  }
  const guns = [...buckets.guns.keys()].sort();
  const ammo = [...buckets.ammo.keys()].sort();
  const atts = [...buckets.attachments.keys()].sort();
  if (!guns.length && !ammo.length) {
    fail('no TACZ-style index (data/<ns>/index/guns|ammo) found in ' + file);
  }
  console.log(file + ' — mod index ids (variant values for GunId/AmmoId/AttachmentId):');
  console.log('\nguns (' + guns.length + ') — GunId values, price key <gun item>#<GunId>:');
  printIdList(guns);
  console.log('\nammo (' + ammo.length + ') — AmmoId values, price key <ammo item>#<AmmoId>:');
  printIdList(ammo);
  console.log('\nattachments (' + atts.length + ') — AttachmentId values:');
  printIdList(atts);
}

function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.help) { console.log(HELP); process.exit(0); }
  if (opts.listVersions) { console.log(VERSION_KEYS.join('\n')); process.exit(0); }
  if (opts.schema) { printSchemaSummary(); process.exit(0); }
  if (opts.catalog) { printCatalog(); process.exit(0); }
  if (opts.fromJar) { printFromJar(opts.fromJar); process.exit(0); }
  if (opts.lang !== 'zh' && opts.lang !== 'en') fail('--lang must be zh or en');
  I18N.setLang(opts.lang);
  if (!VERSION_KEYS.includes(opts.version)) {
    fail("unknown --version '" + opts.version + "'. Valid keys:\n  " + VERSION_KEYS.join('\n  '));
  }
  if (!opts.files.length) fail('no box file given');

  // prices: explicit flag, else _prices.json beside the first box file
  let pricesPath = opts.prices;
  if (!pricesPath) {
    const first = opts.files[0];
    const base = existsSync(first) && statSync(first).isDirectory() ? first : dirname(first);
    const candidate = join(base, '_prices.json');
    if (existsSync(candidate)) pricesPath = candidate;
  }
  let pricesObj = null;
  if (pricesPath) pricesObj = readJson(pricesPath, 'prices');
  if (pricesObj != null && (typeof pricesObj !== 'object' || Array.isArray(pricesObj))) {
    fail("prices '" + pricesPath + "' must be a flat object (id -> price)");
  }

  const outFiles = [];
  let errors = 0;
  let warnings = 0;
  for (const file of opts.files) {
    const boxObj = readJson(file, 'box');
    const fileName = basename(file).replace(/\.json$/i, '');
    const res = NS.boxToState(boxObj, fileName);
    const state = res.state;
    state.versionKey = opts.version;
    if (pricesObj) NS.mergePrices(state, pricesObj);
    const issues = NS.validate(state, opts.version).map((it) => {
      const message = I18N.t(it.key, it.vars);
      if (it.level === 'error') errors++;
      else if (it.level === 'warn') warnings++;
      return { level: it.level, path: it.path, key: it.key, vars: it.vars, message };
    });
    outFiles.push({
      file,
      ok: !issues.some((it) => it.level === 'error'),
      issues,
    });
  }

  const ok = errors === 0;
  const summary = { files: outFiles.length, errors, warnings, prices: pricesPath };
  if (opts.json) {
    console.log(JSON.stringify({
      tool: 'csgo-box-validate',
      version: opts.version,
      lang: opts.lang,
      ok,
      summary,
      files: outFiles,
    }, null, 2));
  } else {
    console.log('CS2-Box offline validator — version: ' + opts.version
      + ' · prices: ' + (pricesPath || 'NOT FOUND (pass --prices; unpriced ids cannot be checked)')
      + ' · lang: ' + opts.lang);
    for (const f of outFiles) {
      console.log('\n' + f.file + '  ' + (f.ok ? 'OK' : 'FAIL'));
      for (const it of f.issues) {
        console.log('  ' + it.level.padEnd(5) + ' ' + it.path + '  ' + it.message + '  [' + it.key + ']');
      }
    }
    console.log('\nsummary: ' + outFiles.length + ' file(s), ' + errors + ' error(s), ' + warnings
      + ' warning(s) — ' + (ok ? 'PASS' : 'FAIL'));
    if (!pricesPath) console.log('note: no prices file checked — every item id MUST exist in _prices.json or the game rejects the box.');
  }
  process.exit(ok ? 0 : 1);
}

try {
  main();
} catch (e) {
  console.error('unexpected failure: ' + (e && e.stack || e));
  process.exit(2);
}
