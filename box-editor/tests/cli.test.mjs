/* CS2-Box box-editor — validator CLI tests.
 * Drives cli/validate.mjs as a real subprocess (it self-loads ../js/, so no
 * build is needed) and asserts the contract an AI agent relies on:
 *   - exit 0 on a valid box, exit 1 when an item id is unpriced
 *   - exit 2 on usage errors (bad JSON, unknown --version) with the key list
 *   - --json machine output and --list-versions
 *   - the shipped dist bundle (built by `npm run build`) behaves identically
 *
 * Run:  node --test tests/cli.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { readFileSync, writeFileSync, mkdtempSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, '..');
const CLI = path.join(root, 'cli', 'validate.mjs');
const BUNDLE = path.join(root, 'dist', 'cli', 'csgo-box-validate.mjs');

const run = (cli, args) => spawnSync(process.execPath, [cli, ...args], { encoding: 'utf8' });

const dir = mkdtempSync(path.join(tmpdir(), 'csbox-cli-'));
const BOX = path.join(dir, 'my_box.json');
const PRICES = path.join(dir, '_prices.json');
const PARTIAL = path.join(dir, '_prices_partial.json');

const box = {
  name: 'CLI 测试箱',
  type: 'csbox',
  random: [60, 30, 15, 6, 2],
  grade1: [{ id: 'minecraft:stone', count: 8 }],
  grade2: [{ id: 'minecraft:iron_ingot' }],
  grade3: [{ id: 'minecraft:gold_ingot', count: [2, 4] }],
  grade4: [{ id: 'minecraft:diamond' }],
  grade5: [{ id: 'minecraft:netherite_scrap' }],
};
writeFileSync(BOX, JSON.stringify(box, null, 2));
writeFileSync(PRICES, JSON.stringify({
  'minecraft:stone': 50,
  'minecraft:iron_ingot': 200,
  'minecraft:gold_ingot': [400, 600],
  'minecraft:diamond': 1000,
  'minecraft:netherite_scrap': 1500,
}, null, 2));
const partial = JSON.parse(readFileSync(PRICES, 'utf8'));
delete partial['minecraft:netherite_scrap'];
writeFileSync(PARTIAL, JSON.stringify(partial, null, 2));

test('valid box + full prices exits 0 with PASS summary', () => {
  const r = run(CLI, [BOX, '--prices', PRICES, '--version', '26.1.2']);
  assert.equal(r.status, 0, 'stdout: ' + r.stdout + ' stderr: ' + r.stderr);
  assert.match(r.stdout, /PASS/);
});

test('unpriced id exits 1 and names the id', () => {
  const r = run(CLI, [BOX, '--prices', PARTIAL, '--version', '26.1.2']);
  assert.equal(r.status, 1);
  assert.ok(r.stdout.includes('minecraft:netherite_scrap'), r.stdout);
  assert.ok(r.stdout.includes('v.unpricedItem'), r.stdout);
});

test('auto-detects _prices.json next to the box file', () => {
  const r = run(CLI, [BOX, '--version', '26.1.2']);
  assert.equal(r.status, 0, r.stdout);
  assert.doesNotMatch(r.stdout, /NOT FOUND/);
});

test('invalid box JSON exits 2 with a message', () => {
  const bad = path.join(dir, 'broken.json');
  writeFileSync(bad, '{ not json');
  const r = run(CLI, [bad]);
  assert.equal(r.status, 2);
  assert.match(r.stderr, /not valid JSON/);
});

test('unknown --version exits 2 and lists the valid keys', () => {
  const r = run(CLI, [BOX, '--version', 'mc-99']);
  assert.equal(r.status, 2);
  assert.match(r.stderr, /forge-1\.20\.1/);
});

test('--json output parses and reports ok=false on unpriced ids', () => {
  const r = run(CLI, [BOX, '--prices', PARTIAL, '--json', '--lang', 'en']);
  assert.equal(r.status, 1);
  const parsed = JSON.parse(r.stdout);
  assert.equal(parsed.ok, false);
  assert.equal(parsed.tool, 'csgo-box-validate');
  assert.ok(parsed.files[0].issues.some((i) => i.key === 'v.unpricedItem' && i.path));
});

test('--list-versions prints the editor version keys', () => {
  const r = run(CLI, ['--list-versions']);
  assert.equal(r.status, 0);
  const keys = r.stdout.trim().split('\n');
  assert.ok(keys.includes('26.1.2') && keys.includes('forge-1.20.1'));
});

test('no args is a usage error (exit 2)', () => {
  const r = run(CLI, []);
  assert.equal(r.status, 2);
});

// The deployed single-file bundle (npm run build) must behave like the source.
if (existsSync(BUNDLE)) {
  test('dist bundle matches source behavior on the unpriced case', () => {
    const r = run(BUNDLE, [BOX, '--prices', PARTIAL, '--lang', 'en']);
    assert.equal(r.status, 1);
    assert.ok(r.stdout.includes('minecraft:netherite_scrap'));
  });
} else {
  console.log('# dist/cli/csgo-box-validate.mjs not built yet — bundle test skipped (run `npm run build`)');
}

/* --------- info commands (token-saving) --------- */

test('--from-jar lists gun/ammo/attachment ids from a TACZ-style jar', async () => {
  const zlib = await import('node:zlib');
  const entries = [
    ['META-INF/MANIFEST.MF', 'Manifest-Version: 1.0'],
    ['assets/tacz/logo.png', 'png-bytes'],
    ['assets/tacz/custom/tacz_default_gun/data/tacz/index/guns/ak47.json', '{"name":"AK-47"}'],
    ['assets/tacz/custom/tacz_default_gun/data/tacz/index/guns/m4a1.json', '{"name":"M4A1"}'],
    ['assets/tacz/custom/tacz_default_gun/data/tacz/index/ammo/556x45.json', '{"name":"5.56"}'],
    ['assets/tacz/custom/tacz_default_gun/data/tacz/index/attachments/scope_x4.json', '{"name":"Scope"}'],
  ].map(([name, text]) => {
    const data = zlib.deflateRawSync(Buffer.from(text, 'utf8'));
    const nameBuf = Buffer.from(name, 'utf8');
    const lh = Buffer.alloc(30 + nameBuf.length + data.length);
    lh.writeUInt32LE(0x04034b50, 0);
    lh.writeUInt16LE(20, 4);
    lh.writeUInt16LE(8, 8);
    lh.writeUInt32LE(data.length, 18);
    lh.writeUInt32LE(Buffer.byteLength(text), 22);
    lh.writeUInt16LE(nameBuf.length, 26);
    nameBuf.copy(lh, 30);
    data.copy(lh, 30 + nameBuf.length);
    return { name, lh, data, size: data.length, raw: Buffer.byteLength(text) };
  });
  const parts = [];
  const central = [];
  let offset = 0;
  for (const e of entries) {
    parts.push(e.lh);
    const cd = Buffer.alloc(46 + Buffer.byteLength(e.name));
    cd.writeUInt32LE(0x02014b50, 0);
    cd.writeUInt16LE(20, 4);
    cd.writeUInt16LE(8, 10);
    cd.writeUInt32LE(e.size, 20);
    cd.writeUInt32LE(e.raw, 24);
    cd.writeUInt16LE(Buffer.byteLength(e.name), 28);
    cd.writeUInt32LE(offset, 42);
    Buffer.from(e.name, 'utf8').copy(cd, 46);
    central.push(cd);
    offset += e.lh.length;
  }
  const cdBuf = Buffer.concat(central);
  parts.push(cdBuf);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(entries.length, 8);
  eocd.writeUInt16LE(entries.length, 10);
  eocd.writeUInt32LE(cdBuf.length, 12);
  eocd.writeUInt32LE(offset, 16);
  parts.push(eocd);
  const jar = path.join(dir, 'fake-tacz.jar');
  writeFileSync(jar, Buffer.concat(parts));

  const r = run(CLI, ['--from-jar', jar]);
  assert.equal(r.status, 0, r.stderr);
  assert.match(r.stdout, /guns \(2\)/);
  assert.match(r.stdout, /tacz:ak47  +tacz:m4a1/);
  assert.match(r.stdout, /tacz:556x45/);
  assert.match(r.stdout, /tacz:scope_x4/);
});

test('--schema prints compact field reference', () => {
  const r = run(CLI, ['--schema']);
  assert.equal(r.status, 0);
  assert.match(r.stdout, /== box top-level fields/);
  assert.match(r.stdout, /pity/);
  assert.match(r.stdout, /== item entry fields/);
  assert.match(r.stdout, /== prices/);
});

test('--catalog prints baked suggestions', () => {
  const r = run(CLI, ['--catalog']);
  assert.equal(r.status, 0);
  assert.match(r.stdout, /items \(2\d\d\)/);
  assert.match(r.stdout, /minecraft:diamond/);
  assert.match(r.stdout, /entity ids \(7\d\)/);
  assert.match(r.stdout, /csgobox:csgo_key/);
});
