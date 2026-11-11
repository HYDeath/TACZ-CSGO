// Generate the server-authoritative Bukkit-material subset of TACZ workbench recipes.
// Usage: node extract_workbench_recipes.mjs <gunpacksRoot> [moreRoots...] <outYml>
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
if (args.length < 2) {
  console.error('usage: node extract_workbench_recipes.mjs <gunpacksRoot> [moreRoots...] <outYml>');
  process.exit(1);
}
const outYml = path.resolve(args.pop());
const roots = args.map(root => path.resolve(root));
const HASH_SUFFIX = /-[0-9a-f]{12}$/i;
const IDENTIFIER = /^[a-z0-9_.-]+:[a-z0-9/._-]+$/;
const RECIPE_TYPE = 'tacz:gun_smith_table_crafting';
const DEFAULT_WORKBENCH = 'tacz:gun_smith_table';

// Exact vanilla item identities representable by Bukkit Material. Modded items,
// NBT predicates and semantic approximations are intentionally not accepted.
const ITEM_TO_MATERIAL = new Map();
const simpleItems = [
  'amethyst_shard', 'blaze_powder', 'blaze_rod', 'bone', 'bone_meal', 'book', 'brick',
  'charcoal', 'clay_ball', 'coal', 'coal_block', 'copper_ingot', 'diamond', 'emerald', 'ender_pearl',
  'ender_eye', 'heart_of_the_sea', 'enchanted_golden_apple', 'ender_chest', 'experience_bottle',
  'feather', 'flint', 'glass', 'glass_pane', 'glow_ink_sac', 'glowstone_dust', 'gold_ingot', 'gold_nugget',
  'gunpowder', 'honeycomb', 'iron_ingot', 'iron_nugget', 'leather', 'magma_cream', 'nautilus_shell',
  'scute', 'turtle_helmet',
  'nether_brick', 'nether_star', 'paper', 'phantom_membrane', 'prismarine_crystals',
  'prismarine_shard', 'quartz', 'rabbit_hide', 'redstone_block', 'shulker_shell', 'slime_ball',
  'stick', 'string', 'sugar', 'tripwire_hook', 'writable_book', 'netherite_ingot',
  'sea_lantern', 'dragon_head', 'echo_shard', 'raw_iron', 'amethyst_block', 'ancient_debris'
];
for (const item of simpleItems) ITEM_TO_MATERIAL.set(`minecraft:${item}`, item.toUpperCase());
// Common aliases found in 1.20.1/26.1.2 vanilla recipe exports.
for (const [alias, item] of Object.entries({
  golden_apple_enchanted: 'enchanted_golden_apple',
  eye_of_ender: 'ender_eye',
  heartofthesea: 'heart_of_the_sea',
  redstone_dust: 'redstone'
})) ITEM_TO_MATERIAL.set(`minecraft:${alias}`, item.toUpperCase());
for (const [item, material] of Object.entries({
  golden_apple: 'GOLDEN_APPLE', nether_quartz: 'QUARTZ', redstone: 'REDSTONE',
  crying_obsidian: 'CRYING_OBSIDIAN', end_crystal: 'END_CRYSTAL', fire_charge: 'FIRE_CHARGE',
  lapis_lazuli: 'LAPIS_LAZULI', glistering_melon_slice: 'GLISTERING_MELON_SLICE',
  copper_block: 'COPPER_BLOCK', diamond_block: 'DIAMOND_BLOCK', emerald_block: 'EMERALD_BLOCK',
  gold_block: 'GOLD_BLOCK', iron_block: 'IRON_BLOCK', lapis_block: 'LAPIS_BLOCK',
  redstone_lamp: 'REDSTONE_LAMP', obsidian: 'OBSIDIAN'
})) ITEM_TO_MATERIAL.set(`minecraft:${item}`, material);
const VANILLA_PLANK_WOODS = ['acacia', 'bamboo', 'birch', 'cherry', 'crimson', 'dark_oak', 'jungle', 'mangrove', 'oak', 'spruce', 'warped'];
for (const wood of VANILLA_PLANK_WOODS) {
  ITEM_TO_MATERIAL.set(`minecraft:${wood}_planks`, `${wood.toUpperCase()}_PLANKS`);
}
for (const wood of VANILLA_PLANK_WOODS.filter(wood => !['bamboo', 'crimson', 'warped'].includes(wood))) {
  ITEM_TO_MATERIAL.set(`minecraft:${wood}_log`, `${wood.toUpperCase()}_LOG`);
  ITEM_TO_MATERIAL.set(`minecraft:${wood}_wood`, `${wood.toUpperCase()}_WOOD`);
  ITEM_TO_MATERIAL.set(`minecraft:stripped_${wood}_log`, `STRIPPED_${wood.toUpperCase()}_LOG`);
  ITEM_TO_MATERIAL.set(`minecraft:stripped_${wood}_wood`, `STRIPPED_${wood.toUpperCase()}_WOOD`);
}
for (const [item, material] of Object.entries({
  crimson_stem: 'CRIMSON_STEM', stripped_crimson_stem: 'STRIPPED_CRIMSON_STEM',
  warped_stem: 'WARPED_STEM', stripped_warped_stem: 'STRIPPED_WARPED_STEM'
})) ITEM_TO_MATERIAL.set(`minecraft:${item}`, material);
for (const color of ['black', 'blue', 'brown', 'cyan', 'gray', 'green', 'light_blue', 'light_gray', 'lime', 'magenta', 'orange', 'pink', 'purple', 'red', 'white', 'yellow']) {
  ITEM_TO_MATERIAL.set(`minecraft:${color}_dye`, `${color.toUpperCase()}_DYE`);
  ITEM_TO_MATERIAL.set(`minecraft:${color}_wool`, `${color.toUpperCase()}_WOOL`);
}

// Forge 1.20.1 common tags are not shipped inside gunpacks, so exact vanilla-backed
// definitions are supplied here. Discovered data-pack tag files merge on top recursively.
const BUILTIN_TAGS = new Map(Object.entries({
  'forge:dusts/glowstone': ['minecraft:glowstone_dust'],
  'forge:dusts/redstone': ['minecraft:redstone'],
  'forge:gems/amethyst': ['minecraft:amethyst_shard'],
  'forge:gems/diamond': ['minecraft:diamond'],
  'forge:gems/emerald': ['minecraft:emerald'],
  'forge:gems/lapis': ['minecraft:lapis_lazuli'],
  'forge:gems/quartz': ['minecraft:nether_quartz'],
  'forge:glass': ['minecraft:glass'],
  'forge:glass/colorless': ['minecraft:glass'],
  'forge:glass_panes': ['minecraft:glass_pane'],
  'forge:glass_panes/colorless': ['minecraft:glass_pane'],
  'forge:gunpowder': ['minecraft:gunpowder'],
  'forge:ingots/copper': ['minecraft:copper_ingot'],
  'forge:ingots/gold': ['minecraft:gold_ingot'],
  'forge:ingots/iron': ['minecraft:iron_ingot'],
  'c:ingots/iron': ['minecraft:iron_ingot'],
  'c:iron_ingots': ['minecraft:iron_ingot'],
  'forge:ingots/netherite': ['minecraft:netherite_ingot'],
  'forge:nuggets/gold': ['minecraft:gold_nugget'],
  'forge:nuggets/iron': ['minecraft:iron_nugget'],
  'forge:rods/wooden': ['minecraft:stick'],
  'forge:storage_blocks/copper': ['minecraft:copper_block'],
  'forge:storage_blocks/diamond': ['minecraft:diamond_block'],
  'forge:storage_blocks/emerald': ['minecraft:emerald_block'],
  'forge:storage_blocks/gold': ['minecraft:gold_block'],
  'forge:storage_blocks/iron': ['minecraft:iron_block'],
  'forge:storage_blocks/lapis': ['minecraft:lapis_block'],
  'forge:storage_blocks/quartz': ['minecraft:quartz_block'],
  'forge:storage_blocks/redstone': ['minecraft:redstone_block'],
  'tacz:feathers': ['minecraft:feather'],
  'tacz:dyes/purple': ['minecraft:purple_dye'],
  'tacz:dyes/lime': ['minecraft:lime_dye'],
  'tacz:dyes/cyan': ['minecraft:cyan_dye'],
  'tacz:dyes/light_blue': ['minecraft:light_blue_dye'],
  'tacz:dyes/green': ['minecraft:green_dye'],
  'tacz:dyes/blue': ['minecraft:blue_dye'],
  'tacz:dyes/red': ['minecraft:red_dye'],
  'tacz:dyes/yellow': ['minecraft:yellow_dye'],
  'tacz:ingots/iron': ['minecraft:iron_ingot'],
  'tacz:ingots/gold': ['minecraft:gold_ingot'],
  'tacz:planks': ['#minecraft:logs_that_burn'],
  'minecraft:planks': ['#minecraft:logs_that_burn'],
  'tacz:leather': ['minecraft:leather'],
  'tacz:nether_stars': ['minecraft:nether_star'],
  'tacz:raw_materials/iron': ['minecraft:raw_iron'],
  'tacz:nuggets/iron': ['minecraft:iron_nugget'],
  'tacz:rods/blaze': ['minecraft:blaze_rod'],
  'tacz:ores/netherite_scrap': ['minecraft:ancient_debris'],
  'tacz:ores/netherite': ['minecraft:ancient_debris'],
  'tacz:storage_blocks/amethyst': ['minecraft:amethyst_block'],
  'tacz:storage_blocks/coal': ['minecraft:coal_block'],
  'tacz:wool': ['#minecraft:wool'],
  'minecraft:wool': [
    'minecraft:black_wool', 'minecraft:blue_wool', 'minecraft:brown_wool', 'minecraft:cyan_wool',
    'minecraft:gray_wool', 'minecraft:green_wool', 'minecraft:light_blue_wool', 'minecraft:light_gray_wool',
    'minecraft:lime_wool', 'minecraft:magenta_wool', 'minecraft:orange_wool', 'minecraft:pink_wool',
    'minecraft:purple_wool', 'minecraft:red_wool', 'minecraft:white_wool', 'minecraft:yellow_wool'
  ],
  'tacz:quartz': ['minecraft:quartz'],

  'minecraft:planks': [
    'minecraft:acacia_planks', 'minecraft:bamboo_planks', 'minecraft:birch_planks',
    'minecraft:cherry_planks', 'minecraft:crimson_planks', 'minecraft:dark_oak_planks',
    'minecraft:jungle_planks', 'minecraft:mangrove_planks', 'minecraft:oak_planks',
    'minecraft:spruce_planks', 'minecraft:warped_planks'
  ],
  'tacz:dusts/glowstone': ['minecraft:glowstone_dust'],
  'tacz:dusts/redstone': ['minecraft:redstone'],
  'tacz:gems/amethyst': ['minecraft:amethyst_shard'],
  'tacz:gems/diamond': ['minecraft:diamond'],
  'tacz:gems/emerald': ['minecraft:emerald'],
  'tacz:gems/lapis': ['minecraft:lapis_lazuli'],
  'tacz:gems/quartz': ['minecraft:nether_quartz'],
  'tacz:glass': ['minecraft:glass'],
  'tacz:glass/colorless': ['minecraft:glass'],
  'tacz:glass_panes': ['minecraft:glass_pane'],
  'tacz:gunpowder': ['minecraft:gunpowder'],
  'tacz:ingots/copper': ['minecraft:copper_ingot'],
  'tacz:ingots/gold': ['minecraft:gold_ingot'],
  'tacz:ingots/iron': ['minecraft:iron_ingot'],
  'c:ingots/iron': ['minecraft:iron_ingot'],
  'c:iron_ingots': ['minecraft:iron_ingot'],
  'tacz:ingots/netherite': ['minecraft:netherite_ingot'],
  'tacz:nuggets/gold': ['minecraft:gold_nugget'],
  'tacz:nuggets/iron': ['minecraft:iron_nugget'],
  'tacz:rods/blaze': ['minecraft:blaze_rod'],
  'tacz:rods/wooden': ['minecraft:stick'],
  'tacz:storage_blocks/copper': ['minecraft:copper_block'],
  'tacz:storage_blocks/diamond': ['minecraft:diamond_block'],
  'tacz:storage_blocks/emerald': ['minecraft:emerald_block'],
  'tacz:storage_blocks/gold': ['minecraft:gold_block'],
  'tacz:storage_blocks/iron': ['minecraft:iron_block'],
  'tacz:storage_blocks/lapis': ['minecraft:lapis_block'],
  'tacz:storage_blocks/quartz': ['minecraft:quartz_block'],
  'tacz:storage_blocks/redstone': ['minecraft:redstone_block'],
  'tacz:dyes/black': ['minecraft:black_dye'],
  'tacz:dyes/brown': ['minecraft:brown_dye'],
  'tacz:dyes/gray': ['minecraft:gray_dye'],
  'tacz:dyes/light_gray': ['minecraft:light_gray_dye'],
  'tacz:dyes/magenta': ['minecraft:magenta_dye'],
  'tacz:dyes/orange': ['minecraft:orange_dye'],
  'tacz:dyes/pink': ['minecraft:pink_dye'],
  'tacz:dyes/white': ['minecraft:white_dye'],
  'minecraft:logs': ['#minecraft:logs_that_burn', 'minecraft:crimson_stem', 'minecraft:stripped_crimson_stem', 'minecraft:warped_stem', 'minecraft:stripped_warped_stem'],
  'minecraft:logs_that_burn': ['minecraft:acacia_log', 'minecraft:birch_log', 'minecraft:cherry_log', 'minecraft:dark_oak_log', 'minecraft:jungle_log', 'minecraft:mangrove_log', 'minecraft:oak_log', 'minecraft:spruce_log']
}));

function walk(dir, acc = []) {
  if (!fs.existsSync(dir)) return acc;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name, 'en'))) {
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
function canonicalId(value, namespace) {
  const raw = String(value);
  const qualified = raw.includes(':') ? raw : `${namespace}:${raw}`;
  const colon = qualified.indexOf(':');
  return `${qualified.slice(0, colon)}:${canonicalPath(qualified.slice(colon + 1))}`;
}
function pointerId(value, namespace, directory) {
  const raw = String(value);
  const prefix = `${directory}/`;
  return canonicalId(raw.includes(':') ? raw : (raw.startsWith(prefix) ? raw.slice(prefix.length) : raw), namespace);
}
function locate(file) {
  const normalized = path.resolve(file).replaceAll('\\', '/');
  const match = normalized.match(/\/data\/([^/]+)\/(recipes?|index\/guns|index\/melee|data\/guns|index\/ammo|index\/blocks|data\/blocks|recipe_filters?|tags\/items)\/(.+)\.json$/i);
  if (!match) return null;
  return { namespace: match[1], section: match[2].toLowerCase(), resourcePath: match[3] };
}
function addCandidate(map, id, candidate) {
  const values = map.get(id) ?? [];
  values.push(candidate);
  values.sort((a, b) => a.priority - b.priority || Number(b.clean) - Number(a.clean) || a.file.localeCompare(b.file, 'en'));
  map.set(id, values);
}
function selected(map, id) {
  for (const candidate of map.get(id) ?? []) {
    const json = readJson(candidate.file);
    if (json) return { json, candidate };
  }
  return null;
}
function yamlString(value) { return `"${String(value).replaceAll('\\', '\\\\').replaceAll('"', '\\"')}"`; }
function inc(map, key) { map.set(key, (map.get(key) ?? 0) + 1); }
function namespaceOf(id) { return id.slice(0, id.indexOf(':')); }
function matchesFilter(recipeId, filter) {
  const matches = values => values.some(value => {
    try { return String(value).startsWith('^') ? new RegExp(String(value)).test(recipeId) : String(value) === recipeId; }
    catch (_) { return false; }
  });
  const whitelist = Array.isArray(filter?.whitelist) ? filter.whitelist : [];
  const blacklist = Array.isArray(filter?.blacklist) ? filter.blacklist : [];
  return (!whitelist.length || matches(whitelist)) && !matches(blacklist);
}

const files = roots.flatMap((root, priority) => walk(root).map(file => ({ file, priority })));
const recipes = new Map(), gunIndexes = new Map(), meleeIndexes = new Map(), gunData = new Map(), blockIndexes = new Map();
const blockData = new Map(), filters = new Map(), itemTags = new Map(), ammoIndexes = new Map();
for (const entry of files) {
  const resource = locate(entry.file);
  if (!resource) continue;
  const candidate = { ...entry, ...resource, clean: !HASH_SUFFIX.test(resource.resourcePath) };
  const id = canonicalId(resource.resourcePath, resource.namespace);
  if (resource.section === 'recipe' || resource.section === 'recipes') addCandidate(recipes, id, candidate);
  else if (resource.section === 'index/guns') addCandidate(gunIndexes, id, candidate);
  else if (resource.section === 'index/melee') addCandidate(meleeIndexes, id, candidate);
  else if (resource.section === 'data/guns') addCandidate(gunData, id, candidate);
  else if (resource.section === 'index/blocks') addCandidate(blockIndexes, id, candidate);
  else if (resource.section === 'data/blocks') addCandidate(blockData, id, candidate);
  else if (resource.section === 'index/ammo') addCandidate(ammoIndexes, id, candidate);
  else if (resource.section === 'recipe_filter' || resource.section === 'recipe_filters') addCandidate(filters, id, candidate);
  else if (resource.section === 'tags/items') addCandidate(itemTags, id, candidate);
}

const tagMembers = new Map(BUILTIN_TAGS);
for (const [id, candidates] of itemTags) {
  const merged = [];
  for (const candidate of [...candidates].reverse()) {
    const json = readJson(candidate.file);
    if (!json || !Array.isArray(json.values)) continue;
    if (json.replace === true) merged.length = 0;
    for (const value of json.values) {
      const member = typeof value === 'string' ? value : value?.id;
      if (!member) continue;
      merged.push(member.startsWith('#') ? `#${canonicalId(member.slice(1), candidate.namespace)}` : canonicalId(member, candidate.namespace));
    }
  }
  if (merged.length) tagMembers.set(id, [...new Set(merged)]);
}
function resolveTag(id, seen = new Set()) {
  if (seen.has(id)) return { error: 'cyclic-tag' };
  const members = tagMembers.get(id);
  if (!members) return { error: 'unresolved-tag' };
  const materials = new Set(), nextSeen = new Set(seen); nextSeen.add(id);
  for (const member of members) {
    if (member.startsWith('#')) {
      const resolved = resolveTag(member.slice(1), nextSeen);
      if (resolved.error) return resolved;
      for (const material of resolved.materials) materials.add(material);
    } else {
      const material = ITEM_TO_MATERIAL.get(member);
      if (!material) return { error: member.startsWith('minecraft:') ? 'unmapped-vanilla-item' : 'custom-item' };
      materials.add(material);
    }
  }
  return materials.size ? { materials: [...materials].sort() } : { error: 'empty-tag' };
}

const workbenches = [];
for (const [indexId] of blockIndexes) {
  const index = selected(blockIndexes, indexId);
  if (!index?.json?.data) continue;
  const data = selected(blockData, pointerId(index.json.data, index.candidate.namespace, 'blocks'))?.json;
  if (!data) continue;
  const workbenchId = indexId;
  const filterId = canonicalId(data.filter ?? 'tacz:default', index.candidate.namespace);
  const filter = selected(filters, filterId)?.json;
  if (filter) workbenches.push({ id: workbenchId, filter });
}
if (!workbenches.length) {
  const filter = selected(filters, 'tacz:default')?.json ?? { whitelist: ['^.*$'], blacklist: [] };
  workbenches.push({ id: DEFAULT_WORKBENCH, filter });
}

function yamlIds(file, pattern) {
  if (!fs.existsSync(file)) return new Set();
  return new Set([...fs.readFileSync(file, 'utf8').matchAll(pattern)].map(match => match[1] ?? match[2]));
}
const resourceDir = path.dirname(outYml);
const knownAttachments = yamlIds(path.join(resourceDir, 'attachments.yml'), /^  "([a-z0-9_.-]+:[a-z0-9/._-]+)":$/gm);
const knownAmmoIds = yamlIds(path.join(resourceDir, 'gun_ammo.yml'), /^  "([a-z0-9_.-]+:[a-z0-9/._-]+)":$/gm);
const knownAmmoGuns = knownAmmoIds;
const knownRegistryGuns = yamlIds(path.join(resourceDir, 'guns.yml'), /^  (?:"([^"]+)"|([^\s:#]+:[^\s:#]+)):\s*$/gm);

const included = [], excluded = new Map(), includedNs = new Map(), excludedNs = new Map();
function reject(recipeId, reason) {
  inc(excluded, reason); inc(excludedNs, `${namespaceOf(recipeId)}/${reason}`);
}
for (const recipeId of [...recipes.keys()].sort()) {
  const resolved = selected(recipes, recipeId), json = resolved?.json;
  if (!json) { reject(recipeId, 'invalid-json'); continue; }
  if (json.type !== RECIPE_TYPE) { reject(recipeId, 'not-workbench-recipe'); continue; }
  const rawResultType = String(json.result?.type ?? '').toUpperCase();
  if (!['GUN', 'ATTACHMENT', 'AMMO', 'THROWABLE'].includes(rawResultType)) { reject(recipeId, 'unsupported-result'); continue; }
  const resultId = canonicalId(json.result?.id ?? '', resolved.candidate.namespace);
  if (rawResultType === 'THROWABLE' && (resultId !== 'lrtactical:c4' || Number(json.result?.count ?? 1) !== 1)) {
    reject(recipeId, 'unsupported-throwable'); continue;
  }
  const resultType = rawResultType === 'GUN' && selected(meleeIndexes, resultId) ? 'MELEE' : rawResultType;
  if (!IDENTIFIER.test(resultId)) { reject(recipeId, 'invalid-result-id'); continue; }
  const resultCount = Number(json.result?.count ?? 1);
  if (!Number.isInteger(resultCount) || resultCount < 1 || resultCount > 64 || ((resultType === 'GUN' || resultType === 'MELEE') && resultCount !== 1)) { reject(recipeId, 'invalid-result-count'); continue; }
  const allowedWorkbenches = workbenches.filter(workbench => matchesFilter(recipeId, workbench.filter)).map(workbench => workbench.id).sort();
  if (!allowedWorkbenches.length) { reject(recipeId, 'filtered-from-workbench'); continue; }

  const output = { type: resultType, id: resultId, count: resultCount, attachments: {} };
  let outputError = null;
  if (resultType === 'ATTACHMENT') {
    // Proxy attachments carry their canonical ID; metadata validation belongs to refit handling.
  } else if (resultType === 'AMMO') {
    // Proxy ammo can represent any extracted ammo ID, including packs without an index file.
  } else if (resultType === 'MELEE') {
    // Proxy melee items carry only their canonical id; display/model data stays client-side.
  } else {
    const gunIndex = selected(gunIndexes, resultId);
    output.displayId = gunIndex?.json?.display ? canonicalId(gunIndex.json.display, gunIndex.candidate.namespace) : resultId;
    const dataId = gunIndex?.json?.data ? pointerId(gunIndex.json.data, gunIndex.candidate.namespace, 'guns') : null;
    const data = dataId ? selected(gunData, dataId)?.json : null;
    const fireModes = Array.isArray(data?.fire_mode) ? data.fire_mode.map(value => String(value).toUpperCase()) : [];
    output.fireMode = fireModes[0] ?? 'SEMI';
    const rawAttachments = json.result?.attachments;
    if (rawAttachments != null && (typeof rawAttachments !== 'object' || Array.isArray(rawAttachments))) outputError = 'invalid-result-attachments';
    for (const [slot, rawId] of Object.entries(rawAttachments ?? {}).sort(([a], [b]) => a.localeCompare(b, 'en'))) {
      const attachmentId = canonicalId(rawId, resolved.candidate.namespace);
      output.attachments[String(slot).toUpperCase()] = attachmentId;
    }
  }
  if (outputError) { reject(recipeId, outputError); continue; }

  if (!Array.isArray(json.materials) || !json.materials.length) { reject(recipeId, 'missing-materials'); continue; }
  const ingredients = [];
  let ingredientError = null;
  for (const raw of json.materials) {
    const item = raw?.item, originalCount = Number(raw?.count ?? 1);
    const count = resultType === 'GUN' && item?.item === 'minecraft:netherite_ingot'
      ? Math.max(50, Math.min(300, originalCount)) : originalCount;
    if (!item || typeof item !== 'object' || !Number.isInteger(count) || count < 1 || count > 2304) { ingredientError = 'invalid-ingredient'; break; }
    if ((item.type && item.type !== 'tacz:partial_nbt') || item.nbt && item.type !== 'tacz:partial_nbt' || item.components) { ingredientError = 'nbt-or-custom-ingredient'; break; }
    let materials;
    let proxy;
    if (typeof item.item === 'string') {
      let itemId = String(item.item).includes(':')
        ? canonicalId(item.item, resolved.candidate.namespace)
        : canonicalId(item.item, 'minecraft');
      let material = ITEM_TO_MATERIAL.get(itemId);
      if (!material && !String(item.item).includes(':')) material = ITEM_TO_MATERIAL.get(`minecraft:${item.item}`);
      if (!material) {
        if (itemId === 'tacz:modern_kinetic_gun' && item.nbt?.GunId) {
          proxy = { type: 'GUN', id: canonicalId(item.nbt.GunId, resolved.candidate.namespace) };
        } else if (itemId === 'tacz:attachment' && item.nbt?.AttachmentId) {
          proxy = { type: 'ATTACHMENT', id: canonicalId(item.nbt.AttachmentId, resolved.candidate.namespace) };
        } else {
          ingredientError = itemId.startsWith('minecraft:') ? 'unmapped-vanilla-item' : 'custom-item'; break;
        }
      } else materials = [material];
    } else if (typeof item.tag === 'string') {
      const tag = resolveTag(canonicalId(item.tag, resolved.candidate.namespace));
      if (tag.error) { ingredientError = tag.error; break; }
      materials = tag.materials;
    } else if (item.type === 'tacz:partial_nbt' && item.item && item.nbt) {
      const itemId = canonicalId(item.item, resolved.candidate.namespace);
      const key = item.nbt.GunId ? 'GUN' : item.nbt.AttachmentId ? 'ATTACHMENT' : null;
      const id = item.nbt.GunId ?? item.nbt.AttachmentId;
      if (!key || !id) { ingredientError = 'unsupported-ingredient'; break; }
      proxy = { type: key, id: canonicalId(id, resolved.candidate.namespace) };
    } else { ingredientError = 'unsupported-ingredient'; break; }
    ingredients.push({ count, materials: materials ?? [], proxy });
  }
  if (ingredientError) { reject(recipeId, ingredientError); continue; }
  const mergedIngredients = [];
  const ingredientByKey = new Map();
  for (const ingredient of ingredients) {
    const key = ingredient.proxy
      ? `proxy:${ingredient.proxy.type}:${ingredient.proxy.id}`
      : `materials:${[...ingredient.materials].sort().join('|')}`;
    const existing = ingredientByKey.get(key);
    if (existing) {
      const mergedCount = existing.count + ingredient.count;
      if (!Number.isSafeInteger(mergedCount) || mergedCount > 2304) {
        ingredientError = 'ingredient-count-overflow';
        break;
      }
      existing.count = mergedCount;
    } else {
      const normalized = { ...ingredient, materials: [...ingredient.materials].sort() };
      ingredientByKey.set(key, normalized);
      mergedIngredients.push(normalized);
    }
  }
  if (ingredientError) { reject(recipeId, ingredientError); continue; }
  if (resultType === 'AMMO') {
    if (resultId === 'bluearchive:ammoyuuka') {
      // Yuuka is authored at its final economy cost; never apply the generic multipliers.
      for (const ingredient of mergedIngredients) {
        if (ingredient.materials.includes('COPPER_INGOT')) ingredient.count = 50;
        if (ingredient.materials.includes('REDSTONE')) ingredient.count = 10;
      }
    } else if (json.yaoguang_ammo_cost_scaled !== true) {
      for (const ingredient of mergedIngredients) {
        if (ingredient.materials.includes('GUNPOWDER')) ingredient.count = Math.ceil(ingredient.count * 1.5);
        if (ingredient.materials.includes('COPPER_INGOT')) ingredient.count = Math.ceil(ingredient.count * 1.2);
      }
    }
  }
  included.push({ id: recipeId, workbenches: allowedWorkbenches, ingredients: mergedIngredients, result: output });
  inc(includedNs, namespaceOf(recipeId));
}

function assertBlueArchiveGunRecipes() {
  const expectedIds = [...recipes.keys()].filter(id => id.startsWith('bluearchive:gun/')).sort();
  if (!expectedIds.length) return;
  if (expectedIds.length !== 31) {
    throw new Error(`Blue Archive gun recipe audit expected 31 source recipes, found ${expectedIds.length}`);
  }
  const includedById = new Map(included.map(recipe => [recipe.id, recipe]));
  for (const id of expectedIds) {
    const recipe = includedById.get(id);
    if (!recipe) throw new Error(`Blue Archive gun recipe was excluded: ${id}`);
    const netherite = recipe.ingredients.filter(ingredient => ingredient.materials.includes('NETHERITE_INGOT'));
    if (netherite.length !== 1 || netherite[0].count !== 50) {
      throw new Error(`Blue Archive gun recipe must require exactly 50 NETHERITE_INGOT: ${id}`);
    }
  }
  if (!includedById.has('bluearchive:gun/mika')) {
    throw new Error('Blue Archive gun recipe missing required audit target: bluearchive:gun/mika');
  }
  console.log(`Blue Archive gun audit passed: ${expectedIds.length} recipes, each requires 50 NETHERITE_INGOT.`);
}
assertBlueArchiveGunRecipes();

let yml = '# Generated by extract_workbench_recipes.mjs from authoritative TACZ recipes.\n';
yml += '# Only exact Bukkit Material alternatives are accepted; custom/NBT inputs are excluded.\n';
yml += 'recipes:\n';
for (const recipe of included) {
  yml += `  ${yamlString(recipe.id)}:\n`;
  yml += `    workbenches: [${recipe.workbenches.map(yamlString).join(', ')}]\n`;
  yml += '    ingredients:\n';
  for (const ingredient of recipe.ingredients) {
    yml += `      - count: ${ingredient.count}\n`;
    if (ingredient.proxy) {
      yml += `        proxy-type: ${ingredient.proxy.type}\n`;
      yml += `        proxy-id: ${yamlString(ingredient.proxy.id)}\n`;
    } else {
      yml += `        materials: [${ingredient.materials.join(', ')}]\n`;
    }
  }
  yml += '    result:\n';
  yml += `      type: ${recipe.result.type}\n`;
  yml += `      id: ${yamlString(recipe.result.id)}\n`;
  yml += `      count: ${recipe.result.count}\n`;
  if (recipe.result.type === 'GUN') {
    yml += `      fire-mode: ${recipe.result.fireMode}\n`;
    yml += `      display-id: ${yamlString(recipe.result.displayId)}\n`;
    const entries = Object.entries(recipe.result.attachments);
    yml += entries.length ? '      attachments:\n' : '      attachments: {}\n';
    for (const [slot, id] of entries) yml += `        ${slot}: ${yamlString(id)}\n`;
  }
}
fs.mkdirSync(path.dirname(outYml), { recursive: true });
fs.writeFileSync(outYml, yml, 'utf8');
const formatCounts = map => [...map].sort(([a], [b]) => a.localeCompare(b, 'en')).map(([key, value]) => `${key}=${value}`).join(', ') || 'none';
console.log(`Scanned ${files.length} JSON files from ${roots.length} root(s); discovered ${recipes.size} logical recipes and ${workbenches.length} workbench(es).`);
console.log(`Included ${included.length}; excluded ${[...excluded.values()].reduce((a, b) => a + b, 0)} -> ${outYml}`);
console.log(`Included namespaces: ${formatCounts(includedNs)}`);
console.log(`Exclusion reasons: ${formatCounts(excluded)}`);
console.log(`Excluded namespace/reason: ${formatCounts(excludedNs)}`);
for (const target of ['vvip', 'tacz', 'mcs2']) {
  const includedTarget = [...includedNs].find(([key]) => key === target)?.[1] ?? 0;
  const excludedTarget = [...excludedNs]
    .filter(([key]) => key.startsWith(`${target}/`))
    .map(([key, count]) => `${key.slice(target.length + 1)}=${count}`);
  console.log(`Audit target ${target}: included=${includedTarget}; excluded=${excludedTarget.join(', ') || 'none'}`);
}
