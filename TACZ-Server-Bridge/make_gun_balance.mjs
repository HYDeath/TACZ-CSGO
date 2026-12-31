// Writes src/main/resources/gun_balance.yml: what every gun does to a PLAYER outside of a match.
//
//   node make_gun_balance.mjs [folder with the gun packs]
//
// The file holds factors on top of gun_damage.yml and the CS2 numbers, so run this again whenever one of
// those two changes. Aims are given per class; the differences between the guns of a class stay, only smaller.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { packGuns, modes } from './make_fire_modes.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.dirname(here);
const res = path.join(here, 'src/main/resources');
const packs = process.argv[2] ?? path.join(root, 'TACZ-Refabricated-26.3/src/main/resources/assets/tacz/custom');
if (!fs.existsSync(packs)) throw new Error('no gun packs at ' + packs);

// ---- aims -------------------------------------------------------------------------------------------------
/** Seconds of hits to the body until somebody without armour is dead. */
const SECONDS = { pistol: 0.95, smg: 0.62, rifle: 0.60, mg: 0.62, dmr: 0.45 };
/** Head against body. */
const HEAD = { pistol: 2, smg: 1.8, rifle: 2, mg: 1.8, dmr: 1.95 };
/**
 * The paid packs copy guns of CrossFire. Paying gives no extra damage, but a gun keeps the difference it has there
 * against the plain gun of its family: damage of one hit and rate of fire, each 1 when nothing is known.
 */
const CF = JSON.parse(fs.readFileSync(path.join(here, 'cf_ratios.json'), 'utf8')).guns;
/** One click for one shot: nobody clicks faster than this, whatever the gun allows. */
const CLICK = 0.14;
/** A bare player must not outlive this many hits of a magazine. */
const magazine = rounds => rounds < 5 ? 99 : rounds < 10 ? rounds - 1 : Math.floor(rounds * 0.8);
/** How much of the present difference inside a class stays (0 none, 1 all), and its limits. */
const KEEP = 0.25, SLOWEST = 1.15, FASTEST = 0.87;
/** One hit to the body, 20 health. Over 20: one shot without protection. The head limit is limits.hardest-hit. */
const ANTI_MATERIEL = { 'tacz:m95': 32, 'tacz:m107': 28, 'bluearchive:makoto': 30, 'bluearchive:miyuu': 30,
    'bluearchive:wakamo': 30, 'bluearchive:wakamoswim': 30, 'bluearchive:otogi': 28, 'lradd:nitro_505': 32, 'vvip:huimie': 28 }; // as hard as our plain M82, the M107
const BOLT = { 'tacz:ai_awp': 23.5, 'lradd:ai_awm': 23.5, 'lradd:axmc': 21, 'lradd:m200': 21, 'tacz:springfield1873': 24,
    'vvip:awmtl': 23.5, 'vvipx:m200huanshen': 21, 'vvipx:98kxs': 18.5, 'tacz:kar98': 18.5, 'tacz:m700': 18, 'cs2_wt:ssg08': 17.5 };
const AWP = 23.5;
/**
 * Seconds between two shots, for guns whose pack has a bolt but no time for it, and for the paid ones whose rate of
 * fire is not that of CrossFire: the 98K is as fast as the plain one there (x0.975), the AWM a little faster (x1.143),
 * the M200 much faster than the plain M200 (x1.314). The packs of both clients have the same rate of fire.
 */
const GAP = { 'tacz:m107': 0.5, 'bluearchive:otogi': 0.5, 'lradd:axmc': 0.9, 'lradd:m200': 1.18, 'lradd:ai_awm': 0.9,
    'vvipx:98kxs': 0.87, 'vvip:awmtl': 0.79,
    'lradd:nitro_505': 2, // one round, then 2.17 seconds of loading
    'vvipx:cophl': 0.1 }; // 800 rounds a minute, but one click for each: only a machine clicks that fast
/** Which share of the reduction a gun undoes, see pierce in the head of the file. */
const KIND = { amr: 'sniper', bolt: 'sniper', rifle: 'rifle', dmr: 'rifle' };
/** The gun of the packs that is the same as one of CS2: both pierce alike. The others are in the middle of their class. */
const SAME = { ak_47: 'tacz:ak47', m4a4: 'tacz:m4a1', m4a1_s: 'tacz:m4a1', aug: 'tacz:aug', awp: 'tacz:ai_awp',
    glock_18: 'tacz:glock_17', desert_eagle: 'tacz:deagle', cz75_auto: 'tacz:cz75', p90: 'tacz:p90', mp5_sd: 'tacz:hk_mp5a5',
    ump_45: 'tacz:ump45', xm1014: 'tacz:m1014' };
/**
 * Armour-piercing that is not the one of the pack: the P90 of the packs says 0.7 where its class has 0.25, and against four
 * pieces of 255 it would be the best submachine gun by far; the 98K satellite is a Kar98k and kills with as many hits as one.
 * Shotguns that would kill through four pieces of Protection 100 in less than 0.7 seconds pierce as little as their class can.
 */
const OWN = { 'tacz:p90': 0.25, 'vvipx:98kxs': 0.4, 'tacz:db_short': 0, 'tacz:db_long': 0, 'tacz:m1014': 0, 'tacz:spas_12': 0, 'tacz:m870': 0,
    'cs2_wt:mag7': 0, 'lradd:mag7': 0, 'zyadd:mag7_hexin': 0 };
/**
 * Loads for the same reason: three hits of the double barrels, four of the quick pumps and automatics. A load at the chest
 * always has some pellets in the head, in the game about 6 % more; the double barrels, which must kill somebody without
 * armour at once, get no more than MOST for that, the others have room for it.
 */
const LOAD = { 'tacz:db_long': 20.5, 'tacz:m1014': 12.9, 'tacz:spas_12': 12.9, 'tacz:m870': 12.9 };
const MOST = { 'tacz:db_short': 21, 'tacz:db_long': 21 };
/** Four pieces of Protection 255 last this long against anything: head, attachments and Power included. */
const FULL = 0.8;
/** The whole load of a shotgun, by its rate of fire; two-round guns a little more. */
const load = (interval, rounds, automatic) => (automatic ? 0.6 : 1) * 24 * interval / (interval + 0.2) + (rounds <= 2 ? 4 : 0);
const LOAD_HEAD = 1.25;
/** miku: the round itself does what the pack says, the blast the rest. */
const LAUNCHER_BLAST = 30;
/** Explosive ammunition adds this share of a hit to the body; it costs the head shots and a sixth of the rate of fire. */
const EXPLOSIVE = 0.5, EXPLOSIVE_LOAD = 0.28;
/** Guns without a client index: nobody can hold them, but a factor does no harm. */
const CLASS = { 'lradd:ai_awm': 'bolt', 'lradd:naigun': 'smg', 'cs2guns:deagle_rflb': 'pistol',
    'mcs2:cs_ak_fuel_injector': 'rifle', 'mcs2:cs_ak_ice_coaled': 'rifle', 'tacz:springfield1873': 'bolt' };
const CLASS_NAME = { pistol: '手枪', smg: '冲锋枪', rifle: '步枪', mg: '机枪', dmr: '半自动狙击枪', bolt: '狙击枪', amr: '反器材狙击枪',
    shotgun: '霰弹枪', launcher: '发射器' };
const NEAR = 5; // blocks: the distance the aims are for; the fall-off of every gun stays as it is

// ---- reading ----------------------------------------------------------------------------------------------
function guns(file) {
    const out = {};
    let top = null, gun = null, section = null;
    for (const raw of fs.readFileSync(path.join(res, file), 'utf8').split('\n')) {
        const line = raw.trimEnd();
        if (!line || line.trim().startsWith('#')) continue;
        let m;
        if ((m = line.match(/^(\S[^:]*):/))) { top = m[1]; gun = null; continue; }
        if (top !== 'guns') continue;
        if ((m = line.match(/^  "?([^":\s]+:[^"\s]+?)"?:$/))) { gun = out[m[1]] = {}; section = null; }
        else if (gun && (m = line.match(/^    ([\w-]+):(?: (.+))?$/))) {
            section = null;
            if (m[2] === undefined) section = m[1];
            else gun[m[1]] = Number.isNaN(Number(m[2])) ? m[2].replace(/"/g, '') : Number(m[2]);
        } else if (gun && section && (m = line.match(/^      - "?([^"]+)"?$/))) (gun[section] ??= []).push(m[1]);
    }
    return out;
}
const types = {}, blows = {}, blasts = {}, fire = {}, semi = new Set();
for (const [id, entry, own] of packGuns(packs)) {
    types[id] = entry.type;
    if (own.bullet?.explosion?.radius > 0) blasts[id] = own.bullet.explosion;
    fire[id] = modes(own);
    if (own.fire_mode && !own.fire_mode.some(m => /auto|burst/i.test(m))) semi.add(id);
    // vvip and vvipx write for 100 health (CombatProfile.HP100_NAMESPACES of the mod).
    const blow = own.melee?.default?.damage;
    if (blow > 0) blows[id] = /^vvipx?:/.test(id) ? blow * 0.2 : blow;
}
const schema = path.join(root, 'cs2-weapon-schema-v3');
const map = JSON.parse(fs.readFileSync(path.join(schema, 'mappings/tacz_gun_ids.json')));
const cs2 = {};
for (const file of fs.readdirSync(path.join(schema, 'weapons'))) if (file.endsWith('.json')) {
    const weapon = JSON.parse(fs.readFileSync(path.join(schema, 'weapons', file)));
    cs2[weapon.id ?? file.slice(0, -5)] = weapon;
}
/** Same order as Cs2WeaponRegistry.outsideMatch. */
function weaponOf(id) {
    const [space, name] = id.split(':');
    if (map.match_only.includes(id)) return null;
    if (map.exact[id]) return map.exact[id];
    if (map.excluded_namespaces.includes(space) || space === 'cs2knife' || space === 'lrtactical') return null;
    const open = map.allowed_namespaces.includes(space);
    if (open && map.exact_paths[name]) return map.exact_paths[name];
    for (const rule of map.path_prefixes) if (rule.namespace === space && name.startsWith(rule.prefix)) return rule.weapon;
    if (open) for (const rule of map.needles) if (rule.any.some(n => id.includes(n))) return rule.weapon;
    return null;
}

// ---- one trigger pull now ---------------------------------------------------------------------------------
const machineGun = id => /:(m249|minigun|rpk|mg42|m60|negev)$/.test(id) || id.includes('_lmg') || id.includes(':lmg_');
function now(g, mode = {}) {
    if (g.cs2) {
        const d = g.cs2.damage;
        const body = d.base * d.range_modifier ** (NEAR / 0.0254 / d.range_interval_cs_units) * 0.2 * (d.pellets ?? 1) * (d.chest_multiplier ?? 1);
        return { body, head: body / (d.chest_multiplier ?? 1) * (d.head_multiplier ?? 4), pellets: d.pellets ?? 1 };
    }
    let near = g.damage;
    for (const step of g.adjust ?? []) { const [to, damage] = step.split(':').map(Number); near = damage; if (to < 0 || NEAR <= to) break; }
    const body = Math.max(0, (near + (mode.damage ?? 0)) * 0.2 - (machineGun(g.id) ? 0.5 : 0));
    const pellets = g.pellets ?? 1;
    return { body, head: body * (pellets >= 2 ? Math.min(g.head ?? 4, 1.5) : g.head ?? 4), pellets };
}
/** The bolt of a gun. The client waits for it, the server has to insist on it. */
const gap = g => GAP[g.id] ?? (g.ammo.bolt === 'manual_action' ? g.ammo['bolt-action'] ?? 0 : 0);
function interval(g) {
    const rpm = Math.max(60, Math.min(1800, g.ammo.rpm ?? 600));
    const ms = Math.max(33, Math.round(60000 / rpm));
    return Math.max(ms, semi.has(g.id) ? CLICK * 1000 : 0, gap(g) * 1000) / 1000;
}
/**
 * How the gun fires in each mode: rounds of a burst, seconds between them and from one trigger pull to the next, and the
 * damage against that of the plain numbers.
 *
 * @param hand no quicker than a hand clicks; without it what the server lets through at most
 */
function ways(g, hand) {
    const own = Object.entries(fire[g.id] ?? {});
    return (own.length ? own : [['AUTO', {}]]).map(([name, m]) => {
        const bolt = hand ? gap(g) : gap(g) - 0.005; // as GunBalance.gapMillis
        const rpm = Math.max(60, Math.min(1800, ((g.ammo.rpm ?? 600) + (m.rpm ?? 0)) * (hand ? 1 : m.heat ?? 1)));
        const pull = m.cycle ? m.cycle / 1000 : Math.max(33, Math.round(60000 / rpm)) / 1000;
        return { shots: m.shots ?? 1, gap: (m.gap ?? 0) / 1000, damage: now(g, m).body / now(g).body,
            cycle: Math.max(pull, bolt, hand && name !== 'AUTO' ? CLICK : 0) };
    });
}
/** Seconds until hit number n. */
const until = (way, n) => Math.floor((n - 1) / way.shots) * way.cycle + (n - 1) % way.shots * way.gap;
/** Seconds until 20 health are gone, in the quickest mode, when a hit in the plain mode takes this much. */
const kills = (all, body) => Math.min(...all.map(way => until(way, Math.ceil(20 / (body * way.damage) - 1e-9))));
function classOf(g) {
    if (/^cs2knife:|knife/.test(g.id) || g.id === 'x27:zeusx27') return null; // blades and the taser have their own rules
    if (g.ammo['ammo-id'] === 'tacz:rpg_rocket' || g.ammo['ammo-id'] === 'tacz:40mm' || g.id.endsWith(':m320')) return null; // the blast does the damage
    if (ANTI_MATERIEL[g.id]) return 'amr';
    if (CLASS[g.id]) return CLASS[g.id];
    if (g.type === 'rpg') return 'launcher';
    if (g.type === 'sniper') return g.ammo.bolt === 'manual_action' || g.weapon === 'awp' || BOLT[g.id] ? 'bolt' : 'dmr';
    if (!CLASS_NAME[g.type]) throw new Error('no class for ' + g.id + ' ' + g.type);
    return g.type;
}

// ---- aims to factors --------------------------------------------------------------------------------------
const ammo = guns('gun_ammo.yml');
const all = Object.entries(guns('gun_damage.yml')).map(([id, d]) => {
    const g = { id, ...d, type: types[id], ammo: ammo[id] ?? {}, weapon: weaponOf(id) };
    g.cs2 = g.weapon ? cs2[g.weapon] : null;
    if (g.weapon && !g.cs2) throw new Error('no CS2 weapon ' + g.weapon);
    g.class = classOf(g);
    return g;
});
const seconds = g => Math.max(0.05, (20 / Math.max(0.05, now(g).body) - 1) * interval(g));
const family = g => g.class + (g.cs2 ? '/cs2' : '/pack');
/** Middle of the armour-piercing of a class. That of CS2 is much higher, but the guns are to be equal behind armour too. */
const ignores = {};
for (const g of all) if (g.class && !g.cs2) (ignores[g.class] ??= []).push(Math.min(1, g['armor-ignore'] ?? 0));
for (const key in ignores) ignores[key] = ignores[key].sort((a, b) => a - b)[ignores[key].length >> 1];
const byId = Object.fromEntries(all.map(g => [g.id, g]));
const ignore = g => Math.min(1, g['armor-ignore'] ?? 0);
/** Times the armour-piercing of the gun: 0.5 in the middle of its class. */
const pierce = g => {
    const middle = ignores[g.class] || 0.25;
    if (!g.cs2) return 0.5 / middle * (OWN[g.id] === undefined ? 1 : OWN[g.id] / (ignore(g) || 1));
    const own = Math.min(1, g.cs2.armor.health_damage_factor_when_armored ?? g.cs2.armor.ratio_vdata * 0.5);
    if (OWN[g.id] !== undefined) return OWN[g.id] / middle * 0.5 / own;
    const same = byId[SAME[g.weapon]];
    return (same ? Math.min(1, (OWN[same.id] ?? ignore(same)) / middle * 0.5) : 0.5) / own;
};
/** The most one trigger pull takes from full protection, so that it lasts FULL seconds at the fastest the server allows. */
const full = g => 19.9 / Math.max(...ways(g, false).map(way => {
    let hits = 1;
    while (until(way, hits + 1) < FULL - 1e-9) hits++;
    return hits;
}));
const middle = {};
for (const g of all) if (g.class) (middle[family(g)] ??= []).push(seconds(g));
for (const key in middle) middle[key] = middle[key].sort((a, b) => a - b)[middle[key].length >> 1];

/** The number of its class, times what CrossFire makes of it. No body hit over 32: four pieces of Protection 255 hold that. */
function aim(g) {
    const to = classAim(g), cf = CF[g.id];
    if (!cf) return to;
    // One hit decides with a sniper rifle, so its rate of fire says nothing about the damage.
    const strength = SECONDS[g.class] ? cf.damage * cf.rate : cf.damage;
    // CrossFire has no gun that needs one hit where its plain one needs two: a tenth more must not make that here.
    const most = !SECONDS[g.class] && to.body < 20 ? 19.5 : 32;
    return { body: Math.min(most, to.body * strength), head: Math.min(60, to.head * strength) };
}
function classAim(g) {
    const i = interval(g);
    if (SECONDS[g.class]) {
        const own = Math.min(SLOWEST, Math.max(FASTEST, (seconds(g) / middle[family(g)]) ** (CF[g.id] ? 0 : KEEP)));
        // Whole shots, or a slow pistol that takes 19 of 20 needs a third one.
        const rounds = g.ammo.capacity ?? 30;
        // One round and then a reload: that one has to be enough.
        const all = ways(g, true), target = SECONDS[g.class] * own;
        let body = 20 * 1.005, best = rounds === 1 ? 0 : Infinity;
        // In whichever mode it is quickest; in the others it takes a little longer.
        for (let shots = 2; best > 0 && shots <= Math.max(2, magazine(rounds)); shots++) for (const way of all) {
            const hit = 20 / shots * 1.005 / way.damage, off = Math.abs(kills(all, hit) - target);
            if (off <= best) { best = off; body = hit; }
        }
        return { body, head: body * HEAD[g.class] };
    }
    if (g.class === 'amr') return { body: ANTI_MATERIEL[g.id], head: 60 };
    if (g.class === 'bolt') {
        const body = BOLT[g.id] ?? AWP;
        return { body, head: body > 20 ? 48 : 38 };
    }
    if (g.class === 'shotgun') { const body = LOAD[g.id] ?? load(i, g.ammo.capacity ?? 5, g.id === 'tacz:aa12'); return { body, most: MOST[g.id] ?? body * LOAD_HEAD }; }
    return { body: now(g).body, head: now(g).head };
}
const round = (n, digits = 3) => Number(n.toFixed(digits));

const lines = fs.readFileSync(path.join(here, 'gun_balance.head.yml'), 'utf8').trimEnd().split('\n');
const names = {};
for (const m of fs.readFileSync(path.join(res, 'guns.yml'), 'utf8').matchAll(/^  ['"]?([\w.-]+:[\w./-]+)['"]?:\n(?:    .*\n)*?    displayName: (.+)$/gm))
    names[m[1]] = m[2].trim().replace(/^['"]|['"]$/g, '').replace(/§./g, '');
const cfNote = g => {
    const cf = CF[g.id];
    if (!cf) return '';
    if (cf.damage === 1 && cf.rate === 1) return '，和同类一样';
    return `，按 CF 里和 ${cf.base} 的差别：伤害 ×${cf.damage}，射速 ×${cf.rate}${SECONDS[g.class] ? '' : '（狙击枪只乘伤害）'}`;
};
let count = 0;
for (const kind of Object.keys(CLASS_NAME)) {
    const list = all.filter(g => g.class === kind);
    if (!list.length) continue;
    lines.push('', `  # ──── ${CLASS_NAME[kind]} ────`);
    for (const g of list) {
        const was = now(g), to = aim(g);
        const body = round(to.body / was.body);
        const head = to.most ? 1 : round(to.head / (was.head * body));
        lines.push(`  # ${names[g.id] ? names[g.id] + '，' : ''}打一下身体 ${round(was.body, 1)} → ${round(to.body, 1)}，打头 ${round(was.head, 1)} → ${round(to.most ? Math.min(to.most, was.head * body) : to.head, 1)}${cfNote(g)}`,
            `  "${g.id}":`, `    body: ${body}`);
        if (to.most) lines.push(`    most: ${round(to.most, 1)}`);
        else lines.push(`    head: ${head}`);
        // Never shorter than what the client makes of it: 66 rounds a minute are 909 milliseconds.
        if (gap(g) > 0) lines.push(`    gap: ${round(gap(g), 4)}`);
        if (KIND[g.class]) lines.push(`    kind: ${KIND[g.class]}`);
        lines.push(`    pierce: ${round(pierce(g))}`);
        if (full(g) < 19.9) lines.push(`    full: ${round(full(g), 2)}`);
        const blow = blows[g.id]; // the one of the pack
        if (blow > 0) lines.push(`    butt: ${round(Math.min(10, blow), 1)}`);
        const blast = blasts[g.id];
        if (blast) {
            // The mod lets a blast reach twice the radius of the pack.
            lines.push(`    blast: ${g.class === 'launcher' ? LAUNCHER_BLAST : round(to.body * (g.class === 'shotgun' ? EXPLOSIVE_LOAD : EXPLOSIVE), 1)}`,
                `    blast-radius: ${round(Math.min(6, blast.radius * 2), 1)}`);
            if (blast.explode) lines.push('    always-explodes: true');
        }
        count++;
    }
}
fs.writeFileSync(path.join(res, 'gun_balance.yml'), lines.join('\n') + '\n');
console.log(count + ' guns, without a factor: ' + all.filter(g => !g.class).map(g => g.id).join(' '));
