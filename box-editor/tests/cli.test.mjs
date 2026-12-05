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
