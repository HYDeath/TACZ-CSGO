// 从 TACZ 枪包 index 与 zh_cn 翻译文件生成 Bridge 纸代理显示名。
// 用法: node extract_proxy_names.mjs <gunpacksRoot> [moreRoots...] <outProperties>
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
if (args.length < 2) {
  console.error('usage: node extract_proxy_names.mjs <gunpacksRoot> [moreRoots...] <outProperties>');
  process.exit(1);
}
const outFile = path.resolve(args.pop());
const roots = args.map(root => path.resolve(root));
const HASH_SUFFIX = /-[0-9a-f]{12}$/i;
const INDEX_KINDS = new Set(['guns', 'ammo', 'attachments', 'melee', 'throwable']);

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
  let out = '', inString = false, quote = '', escaped = false;
  for (let i = 0; i < src.length; i++) {
    const char = src[i], next = src[i + 1];
    if (inString) {
      out += char;
      if (escaped) escaped = false;
      else if (char === '\\') escaped = true;
      else if (char === quote) inString = false;
    } else if (char === '"' || char === "'") {
      inString = true; quote = char; out += char;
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
function canonicalPath(value) { return String(value).replace(HASH_SUFFIX, ''); }
function escapeProperty(value) {
  return String(value).replace(/\\/g, '\\\\').replace(/\n/g, '\\n').replace(/\r/g, '\\r');
}
function indexLocation(file) {
  const normalized = path.resolve(file).replaceAll('\\', '/');
  const match = normalized.match(/\/data\/([^/]+)\/index\/([^/]+)\/(.+)\.json$/i);
  if (!match || !INDEX_KINDS.has(match[2].toLowerCase())) return null;
  return { namespace: match[1], kind: match[2].toLowerCase(), resourcePath: canonicalPath(match[3]) };
}

const files = roots.flatMap((root, priority) => walk(root).map(file => ({ file, priority })));
const translations = new Map();
for (const { file, priority } of files) {
  if (!/\/lang\/zh_cn\.json$/i.test(file.replaceAll('\\', '/'))) continue;
  const json = readJson(file);
  if (!json || typeof json !== 'object') continue;
  for (const [key, value] of Object.entries(json)) {
    if (typeof value !== 'string') continue;
    const current = translations.get(key);
    if (!current || priority >= current.priority) translations.set(key, { value, priority });
  }
}

const candidates = new Map();
for (const { file, priority } of files) {
  const location = indexLocation(file);
  if (!location) continue;
  const json = readJson(file);
  if (!json || typeof json.name !== 'string') continue;
  const translated = translations.get(json.name)?.value;
  if (!translated || translated === json.name) continue;
  const id = `${location.namespace}:${location.resourcePath}`;
  const key = `${location.kind}.${id}`;
  const clean = !HASH_SUFFIX.test(file.replace(/\.json$/i, ''));
  const current = candidates.get(key);
  if (!current || priority > current.priority || (priority === current.priority && clean && !current.clean)) {
    candidates.set(key, { name: translated, priority, clean });
  }
}

let output = '# Generated from TACZ gun-pack index names and zh_cn translations.\n';
for (const key of [...candidates.keys()].sort((a, b) => a.localeCompare(b, 'en'))) {
  output += `${key.replaceAll(':', '\\:')}=${escapeProperty(candidates.get(key).name)}\n`;
}
fs.mkdirSync(path.dirname(outFile), { recursive: true });
fs.writeFileSync(outFile, output, 'utf8');
const counts = new Map();
for (const key of candidates.keys()) {
  const kind = key.slice(0, key.indexOf('.'));
  counts.set(kind, (counts.get(kind) ?? 0) + 1);
}
console.log(`Scanned ${files.length} JSON files from ${roots.length} root(s).`);
console.log(`Generated ${candidates.size} names -> ${outFile}`);
console.log([...counts].sort().map(([kind, count]) => `${kind}=${count}`).join(', '));
