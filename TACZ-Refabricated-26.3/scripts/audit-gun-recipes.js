#!/usr/bin/env node
const fs = require("fs");
const path = require("path");

const root = path.resolve(__dirname, "..");
const custom = path.join(root, "src", "main", "resources", "assets", "tacz", "custom");
const restore = process.argv.includes("--restore");

function parse(file) {
    return JSON.parse(fs.readFileSync(file, "utf8")
        .replace(/\/\*[\s\S]*?\*\//g, "")
        .replace(/^\s*\/\/.*$/gm, "")
        .replace(/,\s*([}\]])/g, "$1"));
}

function walk(directory, files = []) {
    if (!fs.existsSync(directory)) return files;
    for (const entry of fs.readdirSync(directory, { withFileTypes: true })) {
        const target = path.join(directory, entry.name);
        entry.isDirectory() ? walk(target, files) : files.push(target);
    }
    return files;
}

function distance(left, right) {
    const row = Array.from({ length: right.length + 1 }, (_, index) => index);
    for (let i = 1; i <= left.length; i++) {
        let diagonal = row[0]; row[0] = i;
        for (let j = 1; j <= right.length; j++) {
            const above = row[j];
            row[j] = Math.min(row[j] + 1, row[j - 1] + 1, diagonal + (left[i - 1] === right[j - 1] ? 0 : 1));
            diagonal = above;
        }
    }
    return row[right.length];
}

function stem(id) { return id.slice(id.indexOf(":") + 1).replace(/[-_]?\d*[a-f0-9]{10,}$/i, ""); }
function outName(id) { return id.slice(id.indexOf(":") + 1).replace(/[^a-z0-9_.-]/gi, "_") + ".json"; }
function defaultMeleeRecipe(id) {
    return {
        materials: [
            { item: { tag: "c:ingots/iron" }, count: 3 },
            { item: { item: "minecraft:stick" }, count: 1 }
        ],
        result: { type: "gun", id },
        type: "tacz:gun_smith_table_crafting"
    };
}

const plural = walk(path.join(root, "src", "main", "resources"))
    .filter(file => file.split(path.sep).includes("recipes"));
const packs = [];
const templates = [];
for (const pe of fs.readdirSync(custom, { withFileTypes: true })) {
    if (!pe.isDirectory()) continue;
    const dr = path.join(custom, pe.name, "data");
    if (!fs.existsSync(dr)) continue;
    for (const ne of fs.readdirSync(dr, { withFileTypes: true })) {
        if (!ne.isDirectory()) continue;
        const namespace = ne.name;
        for (const kind of ["guns", "melee"]) {
            const indexRoot = path.join(dr, namespace, "index", kind);
            if (!fs.existsSync(indexRoot)) continue;
            const recipeKind = kind === "guns" ? "gun" : "melee";
            const recipeRoot = path.join(dr, namespace, "recipe", recipeKind);
            const indexes = fs.readdirSync(indexRoot).filter(file => file.endsWith(".json")).map(file => {
                const document = parse(path.join(indexRoot, file));
                return { id: document.id || `${namespace}:${file.slice(0, -5)}`, type: document.type || "unknown" };
            });
            const recipes = fs.existsSync(recipeRoot) ? fs.readdirSync(recipeRoot).filter(file => file.endsWith(".json")).map(file => {
                const document = parse(path.join(recipeRoot, file));
                return { file, document, id: document.result && document.result.id };
            }) : [];
            const indexMap = new Map(indexes.map(index => [index.id, index]));
            const packTemplates = recipes.filter(recipe => recipe.id && Array.isArray(recipe.document.materials))
                .map(recipe => ({ ...recipe, pack: pe.name, namespace, type: indexMap.get(recipe.id)?.type || "unknown" }));
            if (kind === "guns") templates.push(...packTemplates);
            packs.push({ pack: pe.name, namespace, kind, recipeRoot, indexes, recipes, templates: packTemplates });
        }
    }
}

let created = 0;
for (const pack of packs) {
    const ids = new Set(pack.recipes.map(recipe => recipe.id).filter(Boolean));
    const missing = pack.indexes.filter(index => !ids.has(index.id));
    if (missing.length) console.log(`${pack.pack}/${pack.namespace}/${pack.kind}: ${missing.length} missing`);
    for (const index of missing) {
        let document;
        if (pack.kind === "melee") {
            document = defaultMeleeRecipe(index.id);
        } else {
            const candidates = [...pack.templates.filter(t => t.type === index.type), ...pack.templates.filter(t => t.type !== index.type),
                ...templates.filter(t => t.type === index.type), ...templates.filter(t => t.type !== index.type)];
            const template = candidates.sort((a, b) => distance(stem(index.id), stem(a.id)) - distance(stem(index.id), stem(b.id)))[0];
            if (!template) { console.error(`  ${index.id}: no template`); continue; }
            document = { materials: template.document.materials, result: { type: "gun", id: index.id }, type: "tacz:gun_smith_table_crafting" };
        }
        console.log(`  ${index.id}`);
        if (restore) {
            fs.mkdirSync(pack.recipeRoot, { recursive: true });
            fs.writeFileSync(path.join(pack.recipeRoot, outName(index.id)), JSON.stringify(document, null, 2) + "\n");
            created++;
        }
    }
}

function count(kind, selector) { return packs.filter(pack => pack.kind === kind).reduce((sum, pack) => sum + selector(pack), 0); }
const missingCount = packs.reduce((sum, pack) => {
    const ids = new Set(pack.recipes.map(recipe => recipe.id).filter(Boolean));
    return sum + pack.indexes.filter(index => !ids.has(index.id)).length;
}, 0) - created;
console.log(`Indexed guns: ${count("guns", pack => pack.indexes.length)}`);
console.log(`Gun recipe results: ${count("guns", pack => pack.recipes.filter(recipe => recipe.id).length)}`);
console.log(`Indexed melee: ${count("melee", pack => pack.indexes.length)}`);
console.log(`Melee recipe results: ${count("melee", pack => pack.recipes.filter(recipe => recipe.id).length) + created}`);
console.log(`Missing indexed entries: ${missingCount}`);
console.log(`Plural recipes paths: ${plural.length}`);
if (restore) console.log(`Created recipes: ${created}`);
for (const file of plural) console.error(`Plural path: ${path.relative(root, file)}`);
if (missingCount || plural.length) process.exitCode = 1;
