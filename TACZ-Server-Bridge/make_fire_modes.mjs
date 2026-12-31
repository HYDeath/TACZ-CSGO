// Writes src/main/resources/fire_modes.yml: what the fire modes of a gun change, from the gun packs of the mod.
//
//   node make_fire_modes.mjs [folder with the gun packs]
//
// Run it again whenever a pack changes; FireModesTest compares the result with the packs of both clients.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));

export function plainJson(file) {
    const s = fs.readFileSync(file, 'utf8').replace(/^\uFEFF/, '');
    let out = '', quoted = false;
    for (let i = 0; i < s.length; i++) {
        if (quoted) { out += s[i]; if (s[i] === '\\') out += s[++i]; else if (s[i] === '"') quoted = false; continue; }
        if (s[i] === '"') { quoted = true; out += s[i]; }
        else if (s.startsWith('//', i)) { while (i < s.length && s[i] !== '\n') i++; out += '\n'; }
        else if (s.startsWith('/*', i)) i = s.indexOf('*/', i + 2) + 1;
        else out += s[i];
    }
    return JSON.parse(out.replace(/,(\s*[}\]])/g, '$1'));
}

/** Every gun of the packs: [id, index, data]. */
export function packGuns(packs) {
    const folders = fs.readdirSync(packs).sort(), out = [];
    for (const pack of folders) {
        const data = path.join(packs, pack, 'data');
        if (!fs.existsSync(data)) continue;
        for (const space of fs.readdirSync(data).sort()) {
            const index = path.join(data, space, 'index/guns');
            if (fs.existsSync(index)) for (const file of fs.readdirSync(index).sort()) if (file.endsWith('.json')) {
                const entry = plainJson(path.join(index, file));
                const [where, name] = entry.data.includes(':') ? entry.data.split(':') : [space, entry.data];
                const at = folders.map(p => path.join(packs, p, 'data', where, 'data/guns', name + '.json')).find(p => fs.existsSync(p));
                if (at) out.push([`${space}:${file.slice(0, -5).replace(/-[0-9a-f]{12}$/, '')}`, entry, plainJson(at)]);
            }
        }
    }
    return out;
}

const ROCKETS = new Set(['tacz:rpg_rocket', 'tacz:40mm']);

/** Upper-case name of the mode to what it changes; numbers that change nothing are left out. */
export function modes(gun) {
    const out = {};
    for (const mode of gun.fire_mode ?? ['auto']) {
        const adjust = gun.fire_mode_adjust?.[mode] ?? {}, to = out[mode.toUpperCase()] = {};
        if (mode === 'burst') {
            const burst = { count: 3, bpm: 200, min_interval: 1, ...gun.burst_data };
            to.cycle = Math.floor(burst.min_interval * 1000);
            // Four rockets at once would beat every armour: a trigger pull stays one rocket, as it was.
            if (burst.count > 1 && !ROCKETS.has(gun.ammo)) Object.assign(to, { shots: burst.count, gap: Math.floor(60000 / burst.bpm) });
        } else if (adjust.rpm) to.rpm = adjust.rpm;
        if (mode !== 'burst' && gun.heat?.max_rpm_mod > 1) to.heat = gun.heat.max_rpm_mod;
        if (adjust.damage) to.damage = adjust.damage;
        if (adjust.head_shot_multiplier) to.head = adjust.head_shot_multiplier;
        if (adjust.armor_ignore) to['armor-ignore'] = adjust.armor_ignore;
    }
    return out;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
    const packs = process.argv[2] ?? path.join(here, '../TACZ-Refabricated-26.3/src/main/resources/assets/tacz/custom');
    const lines = ['# What the fire modes of a gun change, from the gun packs. Written by make_fire_modes.mjs: do not edit.',
        '# The plugin reads it from its own jar; it is not copied to the folder of the server.',
        '# rpm, damage, head, armor-ignore: added to the numbers of gun_ammo.yml and gun_damage.yml. heat: the most a hot barrel makes of',
        '# the rate. cycle: milliseconds from one burst to the next, shots and gap: rounds of a burst and milliseconds between them.',
        '# Guns that are not here fire the same in every mode.', 'guns:'];
    let count = 0;
    const all = packGuns(packs);
    for (const [id, , gun] of all) {
        const own = modes(gun);
        if (!Object.values(own).some(m => Object.keys(m).length)) continue;
        lines.push(`  "${id}":`);
        for (const [mode, m] of Object.entries(own)) lines.push(`    ${mode}: {${Object.entries(m).map(([k, v]) => `${k}: ${v}`).join(', ')}}`);
        count++;
    }
    fs.writeFileSync(path.join(here, 'src/main/resources/fire_modes.yml'), lines.join('\n') + '\n');
    console.log(`${count} of ${all.length} guns have modes that differ`);
}
