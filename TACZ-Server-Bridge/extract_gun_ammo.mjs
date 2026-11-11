// 从 TACZ 枪包 JSON 提取每把枪的服务端权威弹匣容量与换弹时长。
// 用法: node extract_gun_ammo.mjs [--catalog <GunID清单.txt>] <gunpacksRoot> [moreRoots...] <outYml>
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
  console.error('usage: node extract_gun_ammo.mjs [--catalog <GunID清单.txt>] <gunpacksRoot> [moreRoots...] <outYml>');
  process.exit(1);
}
const outYml = args.pop();
const roots = args;

const HASH_SUFFIX = /-[0-9a-f]{12}$/i;
const RESOURCE_ID = /^[a-z0-9_.-]+:[a-z0-9_./-]+$/i;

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
function reloadPhase(reload, phase, key) {
  const segment = reload && typeof reload === 'object' ? reload[phase] : null;
  return segment && typeof segment === 'object' ? Number(segment[key] ?? 0) : 0;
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
    if (!data) continue;
    const capacity = Number(data.ammo_amount);
    if (!Number.isFinite(capacity) || capacity <= 0) continue;
    const ammoId = typeof data.ammo === 'string' && RESOURCE_ID.test(data.ammo)
      ? data.ammo.toLowerCase() : 'tacz:556x45';
    const rawRpm = Number(data.rpm);
    const rpm = Number.isFinite(rawRpm) && rawRpm > 0 ? Math.trunc(rawRpm) : 600;
    // 服务端补弹时机必须与 MOD 客户端一致：原版在 feed(装填)阶段结束、进入 finishing(收尾)阶段时
    // 通过 defaultReloadFinishing -> putAmmoInMagazine 补弹（见 ModernKineticGunItem.defaultTickReload），
    // 而非在 cooldown(整段动画)结束时。若取 cooldown，则服务端补弹会比客户端动画晚 cooldown-feed 秒，
    // 表现为"换弹动作做完后还要等 1-3 秒子弹才上膛"（MAG7 / ULTIMAX100 等 feed 与 cooldown 差距大的枪尤为明显）。
    // 因此优先取 feed；仅当 feed 缺失/为 0 时回退到 cooldown 以保证有非零时长。
    let emptySec = reloadPhase(data.reload, 'feed', 'empty');
    let tacticalSec = reloadPhase(data.reload, 'feed', 'tactical');
    if (!(emptySec > 0)) emptySec = reloadPhase(data.reload, 'cooldown', 'empty');
    if (!(tacticalSec > 0)) tacticalSec = reloadPhase(data.reload, 'cooldown', 'tactical');
    // 拉栓循环时长：MOD 中开火后到能再次开火，manual_action 枪必须经过 bolt_action_time
    // （见 LivingEntityShoot: isBolting 期间禁止开火 / ModernKineticGunItem.defaultTickBolt）。
    // Bukkit 桥无实体数据同步，客户端 getSynIsBolting 恒 false，故必须由服务端按此值门控拉栓完成，
    // 否则拉栓狙击可无视拉栓动作按 RPM 连续开火（问题6）。
    const rawBoltAction = Number(data.bolt_action_time);
    const boltActionSec = Number.isFinite(rawBoltAction) && rawBoltAction > 0 ? rawBoltAction : 0;
    profile = {
      ammoId,
      capacity: Math.trunc(capacity),
      bolt: String(data.bolt ?? 'open_bolt'),
      rpm,
      emptySec: Number.isFinite(emptySec) ? emptySec : 0,
      tacticalSec: Number.isFinite(tacticalSec) ? tacticalSec : 0,
      boltActionSec,
      // Already blocks/tick (TACZ JSON speed / 20). Rocket sim must not divide again.
      projectileSpeed: Number(data.bullet?.speed) > 0 ? Number(data.bullet.speed) / 20 : 18,
      projectileGravity: Number(data.bullet?.gravity) >= 0 ? Number(data.bullet.gravity) : 0,
      projectileFriction: Number(data.bullet?.friction) >= 0 ? Number(data.bullet.friction) : 0.01,
      fireModes: Array.isArray(data.fire_mode) ? data.fire_mode
        .map(mode => String(mode).toUpperCase())
        .filter(mode => ['AUTO', 'SEMI', 'BURST'].includes(mode)) : [],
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
let yml = '# 自动生成: 每把枪的服务端权威弹药数据 (逻辑 GunId，已去除 12-hex 构建副本)\n';
yml += '# capacity=基础弹匣容量  bolt=枪机类型  rpm=每分钟射速  reload-empty/reload-tactical=空仓/战术换弹的补弹(feed)时机秒数(与MOD客户端上膛一致)\n';
yml += '# bolt-action=手动/闭膛枪开火后拉栓循环秒数(仅非0时输出;服务端按此门控再次上膛,防止无视拉栓连发)\n';
yml += '# 服务端开火扣弹/射速限制/换弹补弹按此表; 手改后 /taczgun reload 或重启生效\n';
yml += 'default:\n  capacity: 30\n  bolt: open_bolt\n  rpm: 600\n  reload-empty: 2.5\n  reload-tactical: 2.0\n';
yml += 'guns:\n';
for (const id of keys) {
  const value = out.get(id);
  yml += `  "${id}":\n`;
  yml += `    ammo-id: ${value.ammoId}\n`;
  yml += `    capacity: ${value.capacity}\n`;
  yml += `    bolt: ${value.bolt}\n`;
  yml += `    rpm: ${value.rpm}\n`;
  yml += `    reload-empty: ${Number(value.emptySec.toFixed(4))}\n`;
  yml += `    reload-tactical: ${Number(value.tacticalSec.toFixed(4))}\n`;
  yml += `    speed: ${Number(value.projectileSpeed.toFixed(4))}\n`;
  yml += `    gravity: ${Number(value.projectileGravity.toFixed(4))}\n`;
  yml += `    friction: ${Number(value.projectileFriction.toFixed(4))}\n`;
  const modes = value.fireModes?.length ? [...new Set(value.fireModes)] : ['AUTO', 'SEMI', 'BURST'];
  yml += `    fire-modes: [${modes.join(', ')}]\n`;
  yml += `    default-fire-mode: ${modes[0]}\n`;
  if (value.boltActionSec > 0) {
    yml += `    bolt-action: ${Number(value.boltActionSec.toFixed(4))}\n`;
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
