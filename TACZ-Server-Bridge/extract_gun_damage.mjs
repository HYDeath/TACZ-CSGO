// 从 TACZ 枪包 JSON 提取权威逻辑 GunId 的伤害、弹丸数与散布数据。
// 用法: node extract_gun_damage.mjs [--catalog <GunID清单.txt>] <gunpacksRoot> [moreRoots...] <outYml>
import fs from 'node:fs';
import path from 'node:path';

const rawArgs = process.argv.slice(2);
const args = [];
let catalogPath = null;
for (let i = 0; i < rawArgs.length; i++) {
  if (rawArgs[i] === '--catalog') catalogPath = rawArgs[++i];
  else args.push(rawArgs[i]);
}
if (!catalogPath && rawArgs.includes('--catalog')) {
  console.error('missing value for --catalog');
  process.exit(1);
}
if (args.length < 2) {
  console.error('usage: node extract_gun_damage.mjs [--catalog <GunID清单.txt>] <gunpacksRoot> [moreRoots...] <outYml>');
  process.exit(1);
}
const outYml = args.pop();
const roots = args;

const HASH_SUFFIX = /-[0-9a-f]{12}$/i;
const RESOURCE_ID = /^[a-z0-9_.-]+:[a-z0-9_./-]+$/i;
const DEFAULT_INACCURACY = { stand: 5, move: 5.75, sneak: 3.5, lie: 2.5, aim: 0.15 };
const DEFAULT_ZONES = { head: 4, chest: 1, stomach: 1.25, limb: 0.75 };

function canonicalPath(value) { return String(value).replace(HASH_SUFFIX, ''); }
function canonicalId(value, namespace) {
  const raw = String(value);
  const qualified = raw.includes(':') ? raw : `${namespace}:${raw}`;
  const colon = qualified.indexOf(':');
  return `${qualified.slice(0, colon)}:${canonicalPath(qualified.slice(colon + 1))}`;
}
function resolvePointer(namespace, value, directory) {
  const raw = String(value);
  const prefix = `${directory}/`;
  const qualified = raw.includes(':') ? raw : `${namespace}:${raw}`;
  const colon = qualified.indexOf(':');
  const pointerNamespace = qualified.slice(0, colon);
  const pointerPath = qualified.slice(colon + 1);
  return canonicalId(`${pointerNamespace}:${pointerPath.startsWith(prefix) ? pointerPath.slice(prefix.length) : pointerPath}`);
}
function isClean(value) { return !HASH_SUFFIX.test(String(value)); }
function readCatalog(file) {
  if (!file) return null;
  return [...new Set(fs.readFileSync(file, 'utf8').split(/\r?\n/)
    .map(line => line.trim())
    .filter(line => RESOURCE_ID.test(line))
    .map(line => canonicalId(line)))];
}
function walk(dir, acc = []) {
  if (!fs.existsSync(dir)) return acc;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const file = path.join(dir, entry.name);
    if (entry.isDirectory()) walk(file, acc);
    else if (entry.isFile() && file.toLowerCase().endsWith('.json')) acc.push(file);
  }
  return acc;
}
function stripJsonc(src) {
  let out = '', inStr = false, quote = '', escaped = false;
  for (let i = 0; i < src.length; i++) {
    const char = src[i], next = src[i + 1];
    if (inStr) {
      out += char;
      if (escaped) escaped = false;
      else if (char === '\\') escaped = true;
      else if (char === quote) inStr = false;
    } else if (char === '"' || char === "'") {
      inStr = true; quote = char; out += char;
    } else if (char === '/' && next === '/') {
      while (i < src.length && src[i] !== '\n') i++;
      out += '\n';
    } else if (char === '/' && next === '*') {
      i += 2;
      while (i < src.length && !(src[i] === '*' && src[i + 1] === '/')) i++;
      i++;
    } else out += char;
  }
  return out.replace(/,(\s*[}\]])/g, '$1');
}
function readJson(file) {
  const raw = fs.readFileSync(file, 'utf8');
  try { return JSON.parse(raw); } catch (_) { /* JSONC fallback */ }
  try { return JSON.parse(stripJsonc(raw)); } catch (_) { return null; }
}
function addCandidate(map, key, candidate) {
  const entries = map.get(key) ?? [];
  entries.push(candidate);
  entries.sort((a, b) => b.priority - a.priority || Number(b.clean) - Number(a.clean) || a.file.localeCompare(b.file, 'en'));
  map.set(key, entries);
}
function firstJson(candidates) {
  for (const candidate of candidates ?? []) {
    const json = readJson(candidate.file);
    if (json) return json;
  }
  return null;
}
function finite(value, fallback) {
  const number = Number(value);
  return Number.isFinite(number) ? number : fallback;
}
function optionalBodyMultiplier(source, keys, fallback) {
  for (const key of keys) {
    if (source?.[key] !== undefined) return finite(source[key], fallback);
  }
  return fallback;
}

const catalog = readCatalog(catalogPath);
const files = roots.flatMap((root, priority) => walk(root).map(file => ({ file, priority })));
const dataCandidates = new Map();
const indexCandidates = new Map();
for (const entry of files) {
  const normalized = entry.file.replace(/\\/g, '/');
  let match = normalized.match(/\/([^/]+)\/data\/guns\/(.+)\.json$/i);
  if (match) {
    addCandidate(dataCandidates, canonicalId(`${match[1]}:${match[2]}`), {
      ...entry, clean: isClean(match[2]), namespace: match[1], rawPath: match[2],
    });
    continue;
  }
  match = normalized.match(/\/([^/]+)\/index\/guns\/(.+)\.json$/i);
  if (match) {
    addCandidate(indexCandidates, canonicalId(`${match[1]}:${match[2]}`), {
      ...entry, clean: isClean(match[2]), namespace: match[1], rawPath: match[2],
    });
  }
}

const out = new Map();
const unresolved = [];
for (const [gunId, candidates] of indexCandidates) {
  let profile = null;
  for (const candidate of candidates) {
    const index = readJson(candidate.file);
    if (!index?.data) continue;
    const data = firstJson(dataCandidates.get(resolvePointer(candidate.namespace, index.data, 'guns')));
    if (!data?.bullet) continue;
    const bullet = data.bullet;
    const extra = bullet.extra_damage ?? {};
    const damage = Number(bullet.damage);
    if (!Number.isFinite(damage) || damage <= 0) continue;
    const inaccuracy = data.inaccuracy ?? {};
    const adjust = Array.isArray(extra.damage_adjust)
      ? extra.damage_adjust.map(item => [item.distance === 'infinite' ? -1 : Number(item.distance), Number(item.damage)])
        .filter(([distance, value]) => Number.isFinite(distance) && Number.isFinite(value))
      : [];
    profile = {
      damage,
      head: optionalBodyMultiplier(extra, ['head_shot_multiplier', 'head_multiplier', 'head'], DEFAULT_ZONES.head),
      chest: optionalBodyMultiplier(extra, ['chest_shot_multiplier', 'chest_multiplier', 'chest', 'body_shot_multiplier'], DEFAULT_ZONES.chest),
      stomach: optionalBodyMultiplier(extra, ['stomach_shot_multiplier', 'stomach_multiplier', 'stomach', 'abdomen_shot_multiplier'], DEFAULT_ZONES.stomach),
      limb: optionalBodyMultiplier(extra, ['limb_shot_multiplier', 'limb_multiplier', 'limb'], DEFAULT_ZONES.limb),
      armorIgnore: finite(extra.armor_ignore, 0),
      pellets: Math.max(1, Math.trunc(finite(bullet.bullet_amount, 1))),
      inaccuracy: Object.fromEntries(Object.entries(DEFAULT_INACCURACY)
        .map(([key, fallback]) => [key, finite(inaccuracy[key], fallback)])),
      adjust,
    };
    break;
  }
  if (profile) out.set(gunId, profile);
  else unresolved.push(gunId);
}

const keys = (catalog ?? [...out.keys()]).filter(id => out.has(id)).sort();
const missingCatalog = catalog ? catalog.filter(id => !out.has(id)) : [];
const catalogSet = new Set(catalog ?? []);
const extra = catalog ? [...out.keys()].filter(id => !catalogSet.has(id)).sort() : [];
let yml = '# 自动生成: TACZ 服务端权威枪械弹道数据（逻辑 GunId，已去除 12-hex 构建副本）\n';
yml += '# damage=整次扳机原始伤害 pellets=每次扳机弹丸数 inaccuracy=各姿态散布 armor-ignore=无视护甲比例\n';
yml += 'schema-version: 2\n';
yml += 'default:\n';
yml += '  damage: 5.0\n  head: 4.0\n  chest: 1.0\n  stomach: 1.25\n  limb: 0.75\n  armor-ignore: 0.0\n  pellets: 1\n';
yml += '  inaccuracy:\n    stand: 5.0\n    move: 5.75\n    sneak: 3.5\n    lie: 2.5\n    aim: 0.15\n';
yml += '  normalization:\n    enabled: false\n    health: 20.0\n    scale: 45.0\n    max: 20.0\n';
yml += '  hitbox:\n    head: 4.0\n    chest: 1.0\n    stomach: 1.25\n    limb: 0.75\n';
yml += '  armor:\n    low-reduction: 0.20\n    low-levels: 20\n    max-reduction: 0.80\n    high-levels: 1020\n';
yml += 'guns:\n';
for (const id of keys) {
  const value = out.get(id);
  yml += `  "${id}":\n`;
  yml += `    damage: ${value.damage}\n`;
  yml += `    head: ${value.head}\n`;
  yml += `    chest: ${value.chest}\n`;
  yml += `    stomach: ${value.stomach}\n`;
  yml += `    limb: ${value.limb}\n`;
  yml += `    armor-ignore: ${value.armorIgnore}\n`;
  yml += `    pellets: ${value.pellets}\n`;
  yml += '    inaccuracy:\n';
  for (const key of Object.keys(DEFAULT_INACCURACY)) yml += `      ${key}: ${value.inaccuracy[key]}\n`;
  if (value.adjust.length) {
    yml += '    adjust:\n';
    for (const [distance, damage] of value.adjust) yml += `      - "${distance}:${damage}"\n`;
  }
}
fs.writeFileSync(outYml, yml, 'utf8');
console.log(`Extracted ${keys.length}/${catalog ? catalog.length : indexCandidates.size} logical GunIds -> ${outYml}`);
if (extra.length) console.warn(`Ignored ${extra.length} profiles outside catalog:\n  ${extra.join('\n  ')}`);
if (missingCatalog.length) {
  console.warn(`Missing ${missingCatalog.length} catalog entries:\n  ${missingCatalog.join('\n  ')}`);
  process.exitCode = 2;
}
if (unresolved.length) console.warn(`Skipped ${unresolved.length} unresolved canonical entries:\n  ${unresolved.join('\n  ')}`);
