#!/usr/bin/env python3
"""Static audit of TACZ gun packs: every index -> data/display -> model/texture/animation/script/sound reference.
usage: pack_audit.py <custom-packs-dir> <mod-assets-dir> <report.json>"""
import json, os, re, struct, sys, collections

packs_dir, mod_assets, out = sys.argv[1], sys.argv[2], sys.argv[3]
HASH = re.compile(r'-[0-9a-f]{12}(?=(\.[a-z0-9_.]+)?$)')
VALID = re.compile(r'^[a-z0-9/._-]+$')

def strip_jsonc(src):
    out=[]; i=0; n=len(src); instr=False; q=''
    while i<n:
        c=src[i]; d=src[i+1] if i+1<n else ''
        if instr:
            out.append(c)
            if c=='\\': out.append(d); i+=2; continue
            if c==q: instr=False
        elif c=='"': instr=True; q=c; out.append(c)
        elif c=='/' and d=='/':
            while i<n and src[i]!='\n': i+=1
            continue
        elif c=='/' and d=='*':
            i+=2
            while i<n and not (src[i]=='*' and i+1<n and src[i+1]=='/'): i+=1
            i+=2; continue
        else: out.append(c)
        i+=1
    return re.sub(r',(\s*[}\]])', r'\1', ''.join(out))

def read_json(path):
    raw=open(path,encoding='utf-8-sig',errors='replace').read()
    try: return json.loads(raw)
    except Exception:
        try: return json.loads(strip_jsonc(raw))
        except Exception as e: return e

# ── collect files: assets/<ns>/<rest>, data/<ns>/<rest>, tagged by pack ─────────
assets={}; data={}; issues=collections.defaultdict(list)
def add_issue(kind, pack, what, detail=''):
    issues[kind].append({'pack':pack,'what':what,'detail':detail})
def walk(root, pack):
    for kind,store in (('assets',assets),('data',data)):
        base=os.path.join(root,kind)
        if not os.path.isdir(base): continue
        for dp,_,fns in os.walk(base):
            for fn in fns:
                if fn=='.DS_Store': continue
                full=os.path.join(dp,fn); rel=os.path.relpath(full,base).replace(os.sep,'/')
                ns,_,rest=rel.partition('/')
                if pack!='<mod>' and not VALID.match(rel):
                    add_issue('invalid-resource-path',pack,f'{kind}/{rel}','uppercase/space/non-ascii: Minecraft refuses to load it')
                store.setdefault((ns,rest),(pack,full))
packs=sorted(p for p in os.listdir(packs_dir) if os.path.isdir(os.path.join(packs_dir,p)))
for p in packs: walk(os.path.join(packs_dir,p),p)
# mod's own assets (not the custom packs)
for ns in os.listdir(mod_assets):
    base=os.path.join(mod_assets,ns)
    if not os.path.isdir(base): continue
    for dp,dns,fns in os.walk(base):
        if os.path.join('tacz','custom') in dp: dns[:]=[]; continue
        for fn in fns:
            rest=os.path.relpath(os.path.join(dp,fn),base).replace(os.sep,'/')
            assets.setdefault((ns,rest),('<mod>',os.path.join(dp,fn)))

def rl(value, default_ns):
    value=str(value)
    return tuple(value.split(':',1)) if ':' in value else (default_ns,value)
def has_asset(ns,rest): return (ns,rest) in assets
def png_size(path):
    try:
        with open(path,'rb') as f:
            h=f.read(24)
        if h[:8]!=b'\x89PNG\r\n\x1a\n': return None
        return struct.unpack('>II',h[16:24])
    except Exception: return None

stats=collections.Counter()
models_checked={}
def check_model(pack, owner, ref, ns_default, tex_ref=None):
    ns,path=rl(ref,ns_default); key=(ns,f'geo_models/{path}.json')
    if key not in assets:
        add_issue('missing-model',pack,owner,f'{ns}:{path}'); return
    if key not in models_checked:
        j=read_json(assets[key][1]); info={'ok':True,'tw':None,'th':None,'bones':set()}
        if isinstance(j,Exception): info['ok']=False; add_issue('bad-model-json',assets[key][0],f'{ns}:{path}',str(j)[:120])
        else:
            geos=j.get('minecraft:geometry') or []
            if isinstance(geos,list) and geos:
                d=geos[0].get('description',{}); info['tw']=d.get('texture_width'); info['th']=d.get('texture_height')
                for b in geos[0].get('bones',[]) or []: info['bones'].add(b.get('name'))
                if not geos[0].get('bones'): add_issue('model-without-bones',assets[key][0],f'{ns}:{path}')
            else:
                legacy=[k for k in j if k.startswith('geometry.')]
                if legacy:
                    g=j[legacy[0]]; info['tw']=g.get('texturewidth'); info['th']=g.get('textureheight')
                    for b in g.get('bones',[]) or []: info['bones'].add(b.get('name'))
                else: info['ok']=False; add_issue('model-no-geometry',assets[key][0],f'{ns}:{path}')
        models_checked[key]=info
    info=models_checked[key]
    if tex_ref and info['ok'] and info['tw'] and info['th']:
        tns,tpath=rl(tex_ref,ns_default); tkey=(tns,f'textures/{tpath}.png')
        if tkey in assets:
            size=png_size(assets[tkey][1])
            if size and (size[0]*info['th']!=size[1]*info['tw']):
                add_issue('texture-aspect-mismatch',pack,owner,f'model {ns}:{path} expects {info["tw"]}x{info["th"]}, texture {tns}:{tpath} is {size[0]}x{size[1]}')
    return info
def check_tex(pack, owner, ref, ns_default, field):
    if ref is None: return
    ns,path=rl(ref,ns_default)
    if not has_asset(ns,f'textures/{path}.png'): add_issue('missing-texture',pack,owner,f'{field}={ns}:{path}')
def check_sounds(pack, owner, sounds, ns_default):
    if not isinstance(sounds,dict): return
    for name,ref in sounds.items():
        if not isinstance(ref,str): continue
        ns,path=rl(ref,ns_default)
        if not has_asset(ns,f'tacz_sounds/{path}.ogg'): add_issue('missing-sound',pack,owner,f'{name}={ns}:{path}')
def check_anim(pack, owner, disp, ns_default, model_info):
    ref=disp.get('animation')
    if ref:
        ns,path=rl(ref,ns_default)
        cands=[f'animations/{path}.animation.json',f'animations/{path}.gltf']
        hit=[c for c in cands if has_asset(ns,c)]
        if not hit: add_issue('missing-animation',pack,owner,f'{ns}:{path}')
        elif hit[0].endswith('.json') and model_info and model_info['bones']:
            j=read_json(assets[(ns,hit[0])][1])
            if isinstance(j,Exception): add_issue('bad-animation-json',pack,owner,f'{ns}:{path} {str(j)[:100]}')
            else:
                anims=j.get('animations',{})
                if not anims: add_issue('animation-file-empty',pack,owner,f'{ns}:{path}')
    sm=disp.get('state_machine')
    if sm:
        ns,path=rl(sm,ns_default)
        if not has_asset(ns,f'scripts/{path}.lua'): add_issue('missing-state-machine',pack,owner,f'{ns}:{path}')
    pa=disp.get('player_animator_3rd')
    if pa:
        ns,path=rl(pa,ns_default)
        if not (has_asset(ns,f'player_animator/{path}.json') or has_asset(ns,f'player_animator/{path}')):
            add_issue('missing-player-animator',pack,owner,f'{ns}:{path}')

def index_files(kind):
    for (ns,rest),(pack,full) in sorted(data.items()):
        m=re.match(rf'index/{kind}/(.+)\.json$',rest)
        if m: yield ns,m.group(1),pack,full
def lookup_data(kind, ref, ns_default):
    ns,path=rl(ref,ns_default); return data.get((ns,f'data/{kind}/{path}.json')), f'{ns}:{path}'
def lookup_display(kind, ref, ns_default):
    ns,path=rl(ref,ns_default); return assets.get((ns,f'display/{kind}/{path}.json')), f'{ns}:{path}'

lang_keys=set()
for (ns,rest),(pack,full) in assets.items():
    if rest.startswith('lang/') and rest.endswith('.json'):
        j=read_json(full)
        if isinstance(j,dict): lang_keys.update(j.keys())
        else: add_issue('bad-lang-json',pack,f'{ns}:{rest}',str(j)[:100])

ammo_ids=set(); attachment_ids={}; gun_ids={}
for ns,name,pack,full in index_files('ammo'): ammo_ids.add(f'{ns}:{name}')
for ns,name,pack,full in index_files('attachments'): attachment_ids[f'{ns}:{name}']=pack
dup_groups=collections.defaultdict(list)

# ── ammo ───────────────────────────────────────────────────────────────────────
for ns,name,pack,full in index_files('ammo'):
    stats['ammo']+=1; owner=f'ammo {ns}:{name}'
    if HASH.search(name): dup_groups['ammo '+ns+':'+HASH.sub('',name)].append(name)
    idx=read_json(full)
    if isinstance(idx,Exception): add_issue('bad-index-json',pack,owner,str(idx)[:100]); continue
    if idx.get('name') and idx['name'] not in lang_keys: add_issue('missing-lang-key',pack,owner,idx['name'])
    if not idx.get('display'): add_issue('index-without-display',pack,owner); continue
    disp_entry,ref=lookup_display('ammo',idx['display'],ns)
    if not disp_entry: add_issue('missing-display',pack,owner,ref); continue
    disp=read_json(disp_entry[1])
    if isinstance(disp,Exception): add_issue('bad-display-json',pack,owner,str(disp)[:100]); continue
    if disp.get('model'): check_model(pack,owner,disp['model'],ns,disp.get('texture'))
    check_tex(pack,owner,disp.get('texture'),ns,'texture'); check_tex(pack,owner,disp.get('slot'),ns,'slot')
    for part in ('shell','ammo_entity'):
        sub=disp.get(part)
        if isinstance(sub,dict):
            if sub.get('model'): check_model(pack,owner+' '+part,sub['model'],ns,sub.get('texture'))
            check_tex(pack,owner+' '+part,sub.get('texture'),ns,'texture')

# ── attachments ────────────────────────────────────────────────────────────────
for ns,name,pack,full in index_files('attachments'):
    stats['attachments']+=1; owner=f'attachment {ns}:{name}'
    if HASH.search(name): dup_groups['attachment '+ns+':'+HASH.sub('',name)].append(name)
    idx=read_json(full)
    if isinstance(idx,Exception): add_issue('bad-index-json',pack,owner,str(idx)[:100]); continue
    if idx.get('name') and idx['name'] not in lang_keys: add_issue('missing-lang-key',pack,owner,idx['name'])
    if idx.get('data'):
        d,ref=lookup_data('attachments',idx['data'],ns)
        if not d: add_issue('missing-data',pack,owner,ref)
        elif isinstance(read_json(d[1]),Exception): add_issue('bad-data-json',pack,owner,ref)
    else: add_issue('index-without-data',pack,owner)
    if not idx.get('display'): add_issue('index-without-display',pack,owner); continue
    disp_entry,ref=lookup_display('attachments',idx['display'],ns)
    if not disp_entry: add_issue('missing-display',pack,owner,ref); continue
    disp=read_json(disp_entry[1])
    if isinstance(disp,Exception): add_issue('bad-display-json',pack,owner,str(disp)[:100]); continue
    if disp.get('model'): check_model(pack,owner,disp['model'],ns,disp.get('texture'))
    elif str(idx.get('type','')).lower() not in ('extended_mag',): add_issue('attachment-without-model',pack,owner,str(idx.get('type')))
    check_tex(pack,owner,disp.get('texture'),ns,'texture'); check_tex(pack,owner,disp.get('slot'),ns,'slot')
    if not disp.get('slot'): add_issue('no-slot-icon',pack,owner)
    lod=disp.get('lod')
    if isinstance(lod,dict):
        if lod.get('model'): check_model(pack,owner+' lod',lod['model'],ns,lod.get('texture'))
        check_tex(pack,owner+' lod',lod.get('texture'),ns,'texture')
    check_sounds(pack,owner,disp.get('sounds'),ns)
    if str(idx.get('type','')).lower()=='scope':
        if disp.get('zoom') in (None,[]) and disp.get('views_fov') in (None,[]): add_issue('scope-without-zoom',pack,owner)

# ── guns ───────────────────────────────────────────────────────────────────────
for ns,name,pack,full in index_files('guns'):
    stats['guns']+=1; owner=f'gun {ns}:{name}'
    if HASH.search(name): dup_groups['gun '+ns+':'+HASH.sub('',name)].append(name)
    idx=read_json(full)
    if isinstance(idx,Exception): add_issue('bad-index-json',pack,owner,str(idx)[:100]); continue
    gun_ids[f'{ns}:{name}']=pack
    if idx.get('name') and idx['name'] not in lang_keys: add_issue('missing-lang-key',pack,owner,idx['name'])
    gd=None
    if idx.get('data'):
        d,ref=lookup_data('guns',idx['data'],ns)
        if not d: add_issue('missing-data',pack,owner,ref)
        else:
            gd=read_json(d[1])
            if isinstance(gd,Exception): add_issue('bad-data-json',pack,owner,f'{ref} {str(gd)[:100]}'); gd=None
    else: add_issue('index-without-data',pack,owner)
    if gd:
        ammo=gd.get('ammo')
        if ammo and ('%s:%s'%rl(ammo,ns)) not in ammo_ids: add_issue('gun-ammo-unknown',pack,owner,str(ammo))
        if not ammo: add_issue('gun-without-ammo',pack,owner)
        for slot,att in (gd.get('builtin_attachments') or {}).items():
            if ('%s:%s'%rl(att,ns)) not in attachment_ids: add_issue('builtin-attachment-unknown',pack,owner,f'{slot}={att}')
        for att in (gd.get('exclusive_attachments') or {}):
            if ('%s:%s'%rl(att,ns)) not in attachment_ids: add_issue('exclusive-attachment-unknown',pack,owner,att)
        sc=gd.get('script')
        if sc:
            sns,spath=rl(sc,ns)
            if (sns,f'scripts/{spath}.lua') not in data: add_issue('missing-data-script',pack,owner,f'{sns}:{spath}')
        if not gd.get('fire_mode'): add_issue('gun-without-fire-mode',pack,owner)
    if not idx.get('display'): add_issue('index-without-display',pack,owner); continue
    disp_entry,ref=lookup_display('guns',idx['display'],ns)
    if not disp_entry: add_issue('missing-display',pack,owner,ref); continue
    disp=read_json(disp_entry[1])
    if isinstance(disp,Exception): add_issue('bad-display-json',pack,owner,str(disp)[:100]); continue
    info=None
    if disp.get('model'): info=check_model(pack,owner,disp['model'],ns,disp.get('texture'))
    else: add_issue('gun-without-model',pack,owner)
    check_tex(pack,owner,disp.get('texture'),ns,'texture')
    for f in ('hud','hud_empty','slot'): check_tex(pack,owner,disp.get(f),ns,f)
    if not disp.get('slot'): add_issue('no-slot-icon',pack,owner)
    lod=disp.get('lod')
    if isinstance(lod,dict):
        if lod.get('model'): check_model(pack,owner+' lod',lod['model'],ns,lod.get('texture'))
        check_tex(pack,owner+' lod',lod.get('texture'),ns,'texture')
    mf=disp.get('muzzle_flash')
    if isinstance(mf,dict): check_tex(pack,owner,mf.get('texture'),ns,'muzzle_flash')
    check_anim(pack,owner,disp,ns,info)
    if not disp.get('animation') and not disp.get('use_default_animation'): add_issue('gun-without-animation',pack,owner)
    check_sounds(pack,owner,disp.get('sounds'),ns)
    snd=disp.get('sounds') or {}
    for must in ('shoot','shoot_3p'):
        if must not in snd: add_issue('gun-missing-core-sound',pack,owner,must)
    if info and info['ok'] and info['bones']:
        for bone,why in (('muzzle_flash','no muzzle flash position'),('shell','no shell ejection position')):
            pass

# ── melee / throwables (LR Tactical style: display id == index id) ────────────────
# the mod's own data/ (not inside a pack) also carries lrtactical indexes
mod_data=os.path.join(os.path.dirname(mod_assets),'data')
if os.path.isdir(mod_data):
    for dp,_,fns in os.walk(mod_data):
        for fn in fns:
            rel=os.path.relpath(os.path.join(dp,fn),mod_data).replace(os.sep,'/'); ns,_,rest=rel.partition('/')
            data.setdefault((ns,rest),('<mod>',os.path.join(dp,fn)))
for kind in ('melee','throwable'):
    for ns,name,pack,full in index_files(kind):
        stats[kind]+=1; owner=f'{kind} {ns}:{name}'
        if HASH.search(name): dup_groups[kind+' '+ns+':'+HASH.sub('',name)].append(name)
        idx=read_json(full)
        if isinstance(idx,Exception): add_issue('bad-index-json',pack,owner,str(idx)[:100]); continue
        if idx.get('name') and idx['name'] not in lang_keys: add_issue('missing-lang-key',pack,owner,idx['name'])
        disp_entry=assets.get((ns,f'display/{kind}/{name}.json'))
        if not disp_entry and kind=='throwable': disp_entry=assets.get(('lrtactical',f'display/{kind}/{name}.json'))
        if not disp_entry: add_issue('missing-display',pack,owner,f'{ns}:{name}'); continue
        disp=read_json(disp_entry[1])
        if isinstance(disp,Exception): add_issue('bad-display-json',pack,owner,str(disp)[:100]); continue
        info=None
        if disp.get('model'): info=check_model(pack,owner,disp['model'],ns,disp.get('texture'))
        else: add_issue(kind+'-without-model',pack,owner)
        check_tex(pack,owner,disp.get('texture'),ns,'texture')
        slot=disp.get('slot_texture') or disp.get('slot')
        check_tex(pack,owner,slot,ns,'slot')
        if not slot: add_issue('no-slot-icon',pack,owner)
        check_anim(pack,owner,disp,ns,info)
        check_sounds(pack,owner,disp.get('sounds'),ns)

for key,names in sorted(dup_groups.items()):
    add_issue('hash-suffixed-duplicate-id',key.split(' ')[1].split(':')[0],key,', '.join(sorted(names)))

report={'stats':dict(stats),'packs':packs,'issues':issues,'gun_ids':sorted(gun_ids),'attachment_ids':sorted(attachment_ids),'ammo_ids':sorted(ammo_ids)}
json.dump(report,open(out,'w',encoding='utf-8'),ensure_ascii=False,indent=1,default=list)
print('indexed:',dict(stats),'| models parsed:',len(models_checked))
for kind in sorted(issues,key=lambda k:-len(issues[k])):
    by=collections.Counter(i['pack'] for i in issues[kind])
    print(f'{len(issues[kind]):5d} {kind:32s} '+' '.join(f'{p}={n}' for p,n in by.most_common(8)))
