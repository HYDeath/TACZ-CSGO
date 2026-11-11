// 从已部署 TACZ 枪包提取服务端权威配件类型、枪槽类型和递归标签兼容性。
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
    let level = 0;
    if (index.data) {
      const resolved = firstJson(attachmentData.get(resolvePointer(candidate.namespace, index.data, 'attachments')));
      const value = Number(resolved?.json?.extended_mag_level ?? 0);
      if (Number.isFinite(value)) level = Math.max(0, Math.min(3, Math.trunc(value)));
    }
    attachments.set(id, { type, level });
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
    if (!types.length && !compatible.length && !capacities.length) continue;
    guns.set(id, { types: [...new Set(types)].sort(), compatible, capacities });
    break;
  }
}

let yml = 'schema-version: 2\n';
yml += '# 自动生成：TACZ 服务端权威配件元数据。禁止使用客户端提交的 ID/类型替代本表。\n';
yml += 'attachments:\n';
for (const id of [...attachments.keys()].sort()) {
  const attachment = attachments.get(id);
  yml += `  ${yamlString(id)}:\n`;
  yml += `    type: ${attachment.type}\n`;
  yml += `    extended-mag-level: ${attachment.level}\n`;
}
yml += 'guns:\n';
for (const id of [...guns.keys()].sort()) {
  const gun = guns.get(id);
  yml += `  ${yamlString(id)}:\n`;
  yml += `    types: [${gun.types.join(', ')}]\n`;
  yml += `    compatible: [${gun.compatible.map(yamlString).join(', ')}]\n`;
  yml += `    extended-mag-capacities: [${gun.capacities.join(', ')}]\n`;
}
fs.mkdirSync(path.dirname(outYml), { recursive: true });
fs.writeFileSync(outYml, yml, 'utf8');
console.log(`Scanned ${files.length} JSON files from ${roots.length} root(s).`);
console.log(`Extracted ${attachments.size} attachments and ${guns.size} non-empty gun profiles -> ${outYml}`);
console.log(`Attachment namespaces: ${countNamespaces(attachments.keys()).map(([ns, count]) => `${ns}=${count}`).join(', ')}`);
console.log(`Gun namespaces: ${countNamespaces(guns.keys()).map(([ns, count]) => `${ns}=${count}`).join(', ')}`);
