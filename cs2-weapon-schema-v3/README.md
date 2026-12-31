# CS2 武器 JSON Schema v3

CS2 武器数据的唯一事实源。建议阅读顺序：

1. 本 README
2. `global/damage_pipeline.json`
3. `schemas/weapon.schema.json`

然后用 `Cs2WeaponRegistry`（Bridge：`cn.yaoguang.taczbridge.cs2data`；MOD：`com.tacz.guns.cs2data`）加载 `weapons/*.json` 与 `mappings/tacz_gun_ids.json`。不要另起一套字段名。

## 接线状态（2026-09-02）

v3 JSON 已作为唯一事实源打进 TACZ-Server-Bridge 与 TACZ-Refabricated jar（资源根 `cs2weapons/`）。

- 映射枪：CS2 距离衰减、部位倍率、护甲公式（Paper 权威）、连续速度散布、持枪移速 `primary`/`secondary`、`cycle_time_seconds` 射速校验
- 未映射枪（vvip / CF 等）：继续 `gun_damage.yml` / `CombatProfile`
- `recoil.pattern` 仍为空，Java 不得假装已有压枪轨迹
- 数字来自 CS2 `weapons.vdata`（`tools/weapons_vdata.csv`，2026-12-26 读取），调手感改 JSON

## 这一版解决了什么

v2 只是静态枪械信息表。v3 达到：

- 34 把标准枪都有独立 JSON
- Java 可以加载并计算**实际伤害**（距离、部位、护甲）
- 精度 / 后坐力 / 急停有明确数据位置，但急停仍然不是技能
- M4A1-S / USP-S 消音器、AUG / SG553 / AWP 开镜走 `primary` / `secondary`
- 射速用 `cycle_time_seconds`，不用 `tick % N`

已用 CS2 `weapons.vdata` 覆盖：散布、恢复时间、备弹、价格、击杀奖励、射程、受击减速、后坐力种子与幅度。
更新步骤：改 `tools/weapons_vdata.csv` → 跑 `python tools/apply_vdata.py` → 把 `weapons.json` 的 `data_revision` 加一（老服务器才会换成新文件）。

`accuracy` 的单位是 vdata 数值 ×1000，`stand` / `crouch` 已含 `spread`，`move` / `jump` / `ladder` / `land` 是该状态的总值。

## 目录

```text
cs2-weapon-schema-v3/
├── README.md
├── weapons.json
├── schemas/weapon.schema.json
├── mappings/
│   └── tacz_gun_ids.json   # TACZ gunId → v3 id
├── global/
│   ├── conversion.json
│   ├── hitboxes.json
│   ├── materials.json
│   └── damage_pipeline.json
├── weapons/*.json          # 34 把枪
└── tools/generate_weapons.py
```

完整示例（字段最全）：`ak_47`、`m4a1_s`、`awp`。其余 31 把字段较少，但伤害、精度、弹药都是 vdata 数值。

## Java 加载

运行时加载器是 `Cs2WeaponRegistry`，不是尚未实现的 `WeaponManager`。

```text
weapons.json + mappings/tacz_gun_ids.json
    ↓
Cs2WeaponRegistry / GunIdMapper
    ↓
Cs2WeaponDefinition
    ↓
Cs2DamagePipeline          // 距离、部位、护甲
Cs2Accuracy                // 连续速度散布
WeaponMoveSpeed            // 持枪移速（仅 Bridge / Arena）
```

禁止在枪械类里直接解析 JSON 字段散落计算。

### 开火模式

`CFiringModeFloat` 映射为：

| JSON | 含义 |
|---|---|
| `primary` | 模式 0：默认。消音器开，或未开镜 |
| `secondary` | 模式 1：消音器关，或已开镜，或连发/蓄力 |

`alt_fire.kind`：`none` / `silencer_toggle` / `scope` / `burst` / `revolver_charge`。

## 伤害怎么算

权威步骤在 `global/damage_pipeline.json`。摘要：

```text
cs_distance = minecraft_blocks / 0.0254
range_damage = base * pow(range_modifier, cs_distance / 500)
hit_damage = range_damage * hitbox_multiplier
if 该部位吃护甲:
    health_factor = armor.ratio_vdata * 0.5
    按 CS 护甲公式扣血和扣护甲，禁止 damage *= penetration_display
穿过方块时按穿透公式扣伤害
内部生命值 100，不要把 36 当成 Minecraft 36 HP
```

霰弹枪：每颗弹丸单独走完管线。

速度只影响 Inaccuracy，**不改变已经命中的伤害**。

## 急停

`movement_accuracy.counter_strafe_is_skill` 恒为 `false`。

精度阈值来自玩家常量，不是每把枪写死 0.34：

```text
accuracy_threshold_speed = weapon.maxSpeed * duck_speed_fraction
```

`duck_speed_fraction` 默认 0.34，见 `global/conversion.json`。

## 换算

| 用途 | 比例 |
|---|---|
| 距离 / 弹道 | `1 CS unit = 0.0254 block` |
| CS2 PvP 移速 | 同上物理比例，自建移动控制器 |
| 若要对齐原版疾跑手感 | `250 u/s → 5.612 block/s` |

两套比例禁止混用。

## 数字来源与缺口

社区战斗数字（价格、伤害、护甲穿透、RPM、换弹、移速、跑动散布、穿透档）来自 2026-07-20 公开武器表，用于把 Schema 跑起来。

实现前必须补：

1. 从 `weapons.vdata` / `CCSWeaponBaseVData` 覆盖全部数值
2. 每把枪的 stand / crouch / jump / land / ladder / fire inaccuracy
3. `recoil_pattern`（现在是空数组 + seed）
4. 开镜 FOV、开镜移速、消音器切换时间
5. Minecraft 方块材质表替换为实测表面

重新生成：

```text
python cs2-weapon-schema-v3/tools/generate_weapons.py
```

不要手改 34 个 JSON 里的战斗数字。改生成器或改原始 VData 导入。
