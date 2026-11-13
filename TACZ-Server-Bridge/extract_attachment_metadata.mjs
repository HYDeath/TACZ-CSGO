// 从已部署 TACZ 枪包提取服务端权威配件类型、枪槽类型、递归标签兼容性，以及配件属性修正(modifiers)。
// 属性修正与 MOD 的 AttachmentPropertyManager 同义：value = (base + Σaddend) × (1 + Σpercent) × Πmultiplier，再过 function。
// 用法: node extract_attachment_metadata.mjs <gunpacksRoot> [moreRoots...] <outYml>
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
if (args.length < 2) {
  console.error('usage: node extract_attachment_metadata.mjs <gunpacksRoot> [moreRoots...] <outYml>');
  process.exit(1);
}
const outYml = path.resolve(args.pop());
const roots = args.map(root => path.resolve(root));

const HASH_SUFFIX = /-[0-9a-f]{12}$/i;
const ATTACHMENT_TYPES = new Set(['SCOPE', 'MUZZLE', 'STOCK', 'GRIP', 'LASER', 'EXTENDED_MAG']);
const RESOURCE_MARKERS = new Set(['index', 'data', 'tacz_tags']);

function canonicalPath(value) { return String(value).replace(HASH_SUFFIX, ''); }
function canonicalId(value, namespace) {
  const raw = String(value);
  const qualified = raw.includes(':') ? raw : `${namespace}:${raw}`;
  const colon = qualified.indexOf(':');
  return `${qualified.slice(0, colon)}:${canonicalPath(qualified.slice(colon + 1))}`;
}
function canonicalMember(value, namespace) {
  const raw = String(value);
  return raw.startsWith('#') ? `#${canonicalId(raw.slice(1), namespace)}` : canonicalId(raw, namespace);
}
function isClean(value) { return !HASH_SUFFIX.test(String(value)); }
function resolvePointer(namespace, value, directory) {
  const raw = String(value);
  const prefix = `${directory}/`;
  const pointer = raw.includes(':') ? raw : `${namespace}:${raw.startsWith(prefix) ? raw.slice(prefix.length) : raw}`;
  return canonicalId(pointer);
}
function walk(dir, acc = []) {
  if (!fs.existsSync(dir)) return acc;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })
    .sort((a, b) => a.name.localeCompare(b.name, 'en'))) {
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
  const raw = fs.readFileSync(file, 'utf8').replace(/^﻿/, '');
  try { return JSON.parse(raw); } catch (_) { /* JSONC fallback */ }
  try { return JSON.parse(stripJsonc(raw)); } catch (_) { return null; }
}
function resourceLocation(file) {
  const parts = path.resolve(file).split(path.sep);
  for (let markerIndex = 0; markerIndex < parts.length; markerIndex++) {
    if (!RESOURCE_MARKERS.has(parts[markerIndex].toLowerCase()) || markerIndex < 1) continue;
    const namespace = parts[markerIndex - 1];
    const marker = parts[markerIndex].toLowerCase();
    const remainder = parts.slice(markerIndex + 1).join('/').replace(/\.json$/i, '');
    if (marker === 'index' && /^(attachments|guns)\//i.test(remainder)) {
      const [kind, ...resourceParts] = remainder.split('/');
      return { namespace, section: `index/${kind.toLowerCase()}`, resourcePath: resourceParts.join('/') };
    }
    if (marker === 'data' && /^(attachments|guns)\//i.test(remainder)) {
      const [kind, ...resourceParts] = remainder.split('/');
      return { namespace, section: `data/${kind.toLowerCase()}`, resourcePath: resourceParts.join('/') };
    }
    if (marker === 'tacz_tags' && /^attachments\//i.test(remainder)) {
      return { namespace, section: 'tags/attachments', resourcePath: remainder.slice('attachments/'.length) };
    }
  }
  return null;
}
function addCandidate(map, key, candidate) {
  const entries = map.get(key) ?? [];
  entries.push(candidate);
  entries.sort((a, b) => b.priority - a.priority || Number(b.clean) - Number(a.clean)
    || a.file.localeCompare(b.file, 'en'));
  map.set(key, entries);
}
function firstJson(candidates) {
  for (const candidate of candidates ?? []) {
    const json = readJson(candidate.file);
    if (json) return { json, candidate };
  }
  return null;
}
function yamlString(value) { return `"${String(value).replace(/\\/g, '\\\\').replace(/"/g, '\\"')}"`; }
function tagValues(json) {
  if (Array.isArray(json)) return json;
  if (json && Array.isArray(json.values)) return json.values;
  return null;
}
function countNamespaces(ids) {
  const counts = new Map();
  for (const id of ids) {
    const namespace = id.slice(0, id.indexOf(':'));
    counts.set(namespace, (counts.get(namespace) ?? 0) + 1);
  }
  return [...counts].sort(([a], [b]) => a.localeCompare(b, 'en'));
}


// ── 配件属性修正 ─────────────────────────────────────────────────────────────
// 只提取服务端要用的属性；后坐力/开镜时间等纯客户端手感留在客户端算。
const MODIFIER_KEYS = ['damage', 'head_shot', 'armor_ignore', 'inaccuracy', 'aim_inaccuracy',
  'sneak_inaccuracy', 'lie_inaccuracy', 'rpm', 'effective_range', 'ammo_speed', 'pierce', 'knockback'];
function finite(value) { const n = Number(value); return value !== null && value !== undefined && Number.isFinite(n) ? n : null; }
function readModifier(raw) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const out = {};
  const addend = finite(raw.addend), percent = finite(raw.percent), multiplier = finite(raw.multiplier);
  if (addend !== null && addend !== 0) out.addend = addend;
  if (percent !== null && percent !== 0) out.percent = percent;
  if (multiplier !== null && multiplier !== 1) out.multiplier = multiplier;
  if (typeof raw.function === 'string' && raw.function.trim()) out.function = raw.function.trim();
  return Object.keys(out).length ? out : null;
}
/** One attachment data JSON (an attachment's own, or a gun's exclusive override) -> server effects. */
function readEffects(data) {
  const effects = { modifiers: {}, level: 0 };
  if (!data || typeof data !== 'object') return effects;
  for (const key of MODIFIER_KEYS) {
    const modifier = readModifier(data[key]);
    if (modifier) effects.modifiers[key] = modifier;
  }
  // 旧写法：inaccuracy_addend 等价于 inaccuracy.addend
  if (!effects.modifiers.inaccuracy) {
    const legacy = finite(data.inaccuracy_addend);
    if (legacy !== null && legacy !== 0) effects.modifiers.inaccuracy = { addend: legacy };
  }
  if (data.silence && typeof data.silence === 'object') {
    const distance = finite(data.silence.distance_addend) ?? 0;
    const sound = data.silence.use_silence_sound === true;
    if (distance !== 0 || sound) effects.silence = { distance, sound };
  }
  if (data.ignite && typeof data.ignite === 'object') {
    const entity = data.ignite.entity === true, block = data.ignite.block === true;
    if (entity || block) effects.ignite = { entity, block };
  }
  if (data.explosion && typeof data.explosion === 'object' && data.explosion.explode === true) {
    effects.explosion = {
      radius: finite(data.explosion.radius) ?? 0,
      damage: finite(data.explosion.damage) ?? 0,
      knockback: data.explosion.knockback === true,
      destroyBlock: data.explosion.destroy_block === true,
    };
  }
  const level = finite(data.extended_mag_level);
  effects.level = level === null ? 0 : Math.max(0, Math.min(3, Math.trunc(level)));
  return effects;
}
function hasEffects(effects) {
  return Object.keys(effects.modifiers).length > 0 || effects.silence || effects.ignite || effects.explosion;
}
function yamlNumber(value) { return Number.isInteger(value) ? String(value) : String(Number(value.toFixed(6))); }
function yamlModifier(modifier) {
  const parts = [];
  if ('addend' in modifier) parts.push(`addend: ${yamlNumber(modifier.addend)}`);
  if ('percent' in modifier) parts.push(`percent: ${yamlNumber(modifier.percent)}`);
  if ('multiplier' in modifier) parts.push(`multiplier: ${yamlNumber(modifier.multiplier)}`);
  if ('function' in modifier) parts.push(`function: ${yamlString(modifier.function)}`);
  return `{${parts.join(', ')}}`;
}
function yamlEffects(effects, indent) {
  let out = '';
  const keys = Object.keys(effects.modifiers).sort();
  if (keys.length) {
    out += `${indent}modifiers:\n`;
    for (const key of keys) out += `${indent}  ${key}: ${yamlModifier(effects.modifiers[key])}\n`;
  }
  if (effects.silence) {
    out += `${indent}silence: {distance-addend: ${yamlNumber(effects.silence.distance)}, use-silence-sound: ${effects.silence.sound}}\n`;
  }
  if (effects.ignite) out += `${indent}ignite: {entity: ${effects.ignite.entity}, block: ${effects.ignite.block}}\n`;
  if (effects.explosion) {
    out += `${indent}explosion: {radius: ${yamlNumber(effects.explosion.radius)}, damage: ${yamlNumber(effects.explosion.damage)}, `
      + `knockback: ${effects.explosion.knockback}, destroy-block: ${effects.explosion.destroyBlock}}\n`;
  }
  return out;
}

const files = roots.flatMap((root, priority) => walk(root).map(file => ({ file, priority })));
const attachmentIndexes = new Map();
const attachmentData = new Map();
const gunIndexes = new Map();
const gunData = new Map();
const tagCandidates = new Map();
const allowCandidates = new Map();
for (const entry of files) {
  const resource = resourceLocation(entry.file);
  if (!resource) continue;
  const candidate = {
    ...entry,
    clean: isClean(resource.resourcePath),
    namespace: resource.namespace,
    rawPath: resource.resourcePath,
  };
  const id = canonicalId(`${resource.namespace}:${resource.resourcePath}`);
  if (resource.section === 'index/attachments') addCandidate(attachmentIndexes, id, candidate);
  else if (resource.section === 'data/attachments') addCandidate(attachmentData, id, candidate);
  else if (resource.section === 'index/guns') addCandidate(gunIndexes, id, candidate);
  else if (resource.section === 'data/guns') addCandidate(gunData, id, candidate);
  else if (resource.section === 'tags/attachments') {
    const relative = canonicalPath(resource.resourcePath);
    const isAllow = relative.startsWith('allow_attachments/');
    const target = isAllow ? allowCandidates : tagCandidates;
    const idPath = isAllow ? relative.slice('allow_attachments/'.length) : relative;
    addCandidate(target, canonicalId(`${resource.namespace}:${idPath}`), candidate);
  }
}

const attachments = new Map();
for (const [id, candidates] of attachmentIndexes) {
  for (const candidate of candidates) {
    const index = readJson(candidate.file);
    const type = String(index?.type ?? '').toUpperCase();
    if (!ATTACHMENT_TYPES.has(type)) continue;
    let effects = readEffects(null);
    if (index.data) {
      const resolved = firstJson(attachmentData.get(resolvePointer(candidate.namespace, index.data, 'attachments')));
      effects = readEffects(resolved?.json);
    }
    attachments.set(id, { type, level: effects.level, effects });
    break;
  }
}

function loadTagMap(candidatesMap) {
  const result = new Map();
  for (const [id, candidates] of candidatesMap) {
    const merged = [];
    for (const candidate of [...candidates].reverse()) {
      const json = readJson(candidate.file);
      const values = tagValues(json);
      if (!values) continue;
      if (json && !Array.isArray(json) && json.replace === true) merged.length = 0;
      merged.push(...values.map(value => canonicalMember(value, candidate.namespace)));
    }
    if (merged.length) result.set(id, [...new Set(merged)]);
  }
  return result;
}
const tags = loadTagMap(tagCandidates);
const allows = loadTagMap(allowCandidates);
function resolve(entries, seen = new Set()) {
  const result = new Set();
  for (const entry of entries ?? []) {
    if (!entry.startsWith('#')) {
      if (attachments.has(entry)) result.add(entry);
      continue;
    }
    const tag = entry.slice(1);
    if (seen.has(tag)) continue;
    const nextSeen = new Set(seen);
    nextSeen.add(tag);
    for (const attachment of resolve(tags.get(tag), nextSeen)) result.add(attachment);
  }
  return result;
}

const guns = new Map();
for (const [id, candidates] of gunIndexes) {
  for (const candidate of candidates) {
    const index = readJson(candidate.file);
    if (!index?.data) continue;
    const resolved = firstJson(gunData.get(resolvePointer(candidate.namespace, index.data, 'guns')));
    if (!resolved?.json) continue;
    const data = resolved.json;
    const types = (Array.isArray(data.allow_attachment_types) ? data.allow_attachment_types : [])
      .map(value => String(value).toUpperCase()).filter(value => ATTACHMENT_TYPES.has(value));
    // 安装权限的唯一权威来源 = allow_attachments/<gunId> 递归标签（与 MOD 的
    // AllowAttachmentTagMatcher.match 完全一致）。exclusive_attachments 不是兼容性声明，而是
    // 「配件已装在本枪上时」的属性覆盖数据（后坐力/弹匣等级等，见 AttachmentDataUtils），因此
    // 绝不能并入 compatible——否则服务端会比 MOD 客户端更宽松，放行客户端根本不会发起的安装。
    const compatible = [...resolve(allows.get(id))].sort();
    const capacities = Array.isArray(data.extended_mag_ammo_amount)
      ? data.extended_mag_ammo_amount.map(Number).filter(Number.isFinite).map(Math.trunc) : [];
    // exclusive_attachments：这把枪上该配件的专属数据，整份替换配件自带的数据（见 AttachmentDataUtils）。
    const exclusive = new Map();
    if (data.exclusive_attachments && typeof data.exclusive_attachments === 'object') {
      for (const [rawId, override] of Object.entries(data.exclusive_attachments)) {
        const attachmentId = canonicalId(rawId, candidate.namespace);
        if (!attachments.has(attachmentId)) continue;
        exclusive.set(attachmentId, readEffects(override));
      }
    }
    // builtin_attachments：枪包自带、不占物品的配件（AWP 的镜等）。代理枪不会自动带上它们，
    // 由服务端在该写的时候（比赛发枪）写进 NBT。
    const builtin = new Map();
    if (data.builtin_attachments && typeof data.builtin_attachments === 'object') {
      for (const [slot, rawId] of Object.entries(data.builtin_attachments)) {
        const type = String(slot).toUpperCase();
        const attachmentId = canonicalId(rawId, candidate.namespace);
        if (ATTACHMENT_TYPES.has(type) && attachments.has(attachmentId)) builtin.set(type, attachmentId);
      }
    }
    if (!types.length && !compatible.length && !capacities.length && !exclusive.size && !builtin.size) continue;
    guns.set(id, { types: [...new Set(types)].sort(), compatible, capacities, exclusive, builtin });
    break;
  }
}

let yml = 'schema-version: 4\n';
yml += '# 自动生成：TACZ 服务端权威配件元数据。禁止使用客户端提交的 ID/类型替代本表。\n';
yml += '# schema 3: 新增 modifiers/silence/ignite/explosion（配件属性修正）与每把枪的 exclusive（专属配件数据）。\n';
yml += '# schema 4: 新增每把枪的 builtin（枪包内置配件）。\n';
yml += 'attachments:\n';
for (const id of [...attachments.keys()].sort()) {
  const attachment = attachments.get(id);
  yml += `  ${yamlString(id)}:\n`;
  yml += `    type: ${attachment.type}\n`;
  yml += `    extended-mag-level: ${attachment.level}\n`;
  yml += yamlEffects(attachment.effects, '    ');
}
yml += 'guns:\n';
for (const id of [...guns.keys()].sort()) {
  const gun = guns.get(id);
  yml += `  ${yamlString(id)}:\n`;
  yml += `    types: [${gun.types.join(', ')}]\n`;
  yml += `    compatible: [${gun.compatible.map(yamlString).join(', ')}]\n`;
  yml += `    extended-mag-capacities: [${gun.capacities.join(', ')}]\n`;
  if (gun.builtin.size) {
    yml += `    builtin: {${[...gun.builtin.keys()].sort().map(type => `${type}: ${yamlString(gun.builtin.get(type))}`).join(', ')}}\n`;
  }
  if (gun.exclusive.size) {
    yml += '    exclusive:\n';
    for (const attachmentId of [...gun.exclusive.keys()].sort()) {
      const effects = gun.exclusive.get(attachmentId);
      yml += `      ${yamlString(attachmentId)}:\n`;
      yml += `        extended-mag-level: ${effects.level}\n`;
      yml += yamlEffects(effects, '        ');
    }
  }
}
fs.mkdirSync(path.dirname(outYml), { recursive: true });
fs.writeFileSync(outYml, yml, 'utf8');
console.log(`Scanned ${files.length} JSON files from ${roots.length} root(s).`);
console.log(`Extracted ${attachments.size} attachments and ${guns.size} non-empty gun profiles -> ${outYml}`);
console.log(`Attachments with server-side effects: ${[...attachments.values()].filter(a => hasEffects(a.effects)).length}; guns with exclusive data: ${[...guns.values()].filter(g => g.exclusive.size).length}`);
console.log(`Attachment namespaces: ${countNamespaces(attachments.keys()).map(([ns, count]) => `${ns}=${count}`).join(', ')}`);
console.log(`Gun namespaces: ${countNamespaces(guns.keys()).map(([ns, count]) => `${ns}=${count}`).join(', ')}`);
