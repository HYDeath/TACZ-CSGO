# `tacz:s2c_action_timeline` — protocol v1

The server-authoritative third-person action timeline. It implements step B of `INVESTIGATION_YSM_TACZ.md`: observers learn which action started, its sequence, how long ago it started on the server, how long it lasts and why it ended, instead of starting a fixed-length guess when a packet arrives.

| Side | Code |
|---|---|
| Encoder (Bridge) | `TACZ-Server-Bridge/.../network/ActionTimeline.java`, sent from `TaczShootHandler` |
| Channel constant | `TaczChannels.S2C_ACTION_TIMELINE`, registered in `TaczBridgePlugin` |
| Decoder (client) | `TACZ-Refabricated-26.3/.../network/message/event/ServerMessageActionTimeline.java`, same file in `TACZ-Refabricated-26.1.2` (ported 2026-11-14) |
| Consumer | `cn.sh1rocu.tacz.compat.YsmActionBridge.markTimeline` / `endTimeline` (actions), `markAimTimeline` / `endAimTimeline` / `markDrawTimeline` (states), read by OpenYSM `TacCompatImpl` |
| Contract tests | Bridge `ActionTimelineTest`, client `ActionTimelineWireTest`. Both pin the same bytes |

## Wire format

```text
u8      version     = 1
VarInt  entityId    acting entity
VarLong sequence    server-wide, strictly increasing; START and END of one action share it
u8      phase       0 START, 1 END
u8      action      0 FIRE, 1 RELOAD, 2 MELEE, 3 MELEE_LEFT, 4 MELEE_RIGHT, 5 AIM, 6 DRAW, 7 PIN
VarInt  elapsedMs   server time from the action start to this packet (no shared clock needed)
VarInt  durationMs  nominal length for START (0 = open-ended: AIM); 0 for END
u8      flags       bit0 interruptible, bit1 empty reload, bit2 shell (per-round) reload
u8      endReason   END only: 1 COMPLETED, 2 CANCELLED, 3 INTERRUPTED, 4 ABORTED; 0 on START
```

Example: a fire START for entity 1 with sequence 1 and duration 250 ms is `01 01 01 00 00 00 FA 01 00 00`.

Actions 5 and 6 were added on 2026-11-14 without a version bump: they use the same layout, and clients that only know actions 0–4 drop them, because they ignore unknown action codes.

## Server rules (Bridge)

- The packet goes **only to observers**: the same nearby, smoke-visibility-filtered set that receives the legacy packet. It never goes to the acting player, whose client already owns its local timeline.
- For each observer, the timeline packet is sent **immediately before** the legacy `s2c_gun_reload` / `s2c_gun_shoot` / `s2c_gun_melee` packet it covers.
- What is sent:
  - **RELOAD** — START when the reload session is created. Duration = the session's reload time (`GunAmmoStore` reload cooldown, empty vs tactical). For shell reloads it is the first feed plus one feed per further missing round. END is sent from every exit of the session:

    | Exit | endReason |
    |---|---|
    | Magazine filled | COMPLETED |
    | `c2s_player_cancel_reload` | CANCELLED |
    | Shell reload interrupted by a shot | INTERRUPTED |
    | Gun missing or changed, no ammo, rewrite failed, gun broke, held-item change, drop | ABORTED |

    Quit and death send no END, because the entity goes away.
  - **FIRE** — one START per accepted shot, 250 ms.
  - **MELEE** — gun bayonet/stock melee, 900 ms.
  - **MELEE_LEFT / MELEE_RIGHT** — LR Tactical knife attacks, duration = the server cooldown (at least 250 ms). Observers previously received nothing for these. Gun-pack knives (`swingKnifeGun`) send the same: 700 ms light, 1050 ms heavy. No END.
  - **AIM** — a state, not a body action, so it runs alongside FIRE/RELOAD. START (duration 0, open-ended) when `c2s_player_aim` turns aim on with a TACZ gun held. END COMPLETED when it turns off. END CANCELLED on draw (weapon switch) or when an aim packet arrives without a gun. The client only reports changes, so the Bridge only sends changes too.
  - **PIN** — a state: a match grenade held with the pin out (`tacz:c2s_csgo_pin`, one boolean). START when it comes out and again every half second with the same sequence, for observers who have come into view; END when it is thrown, put away or its player is dead. The client shows it as "uses the item in the hand", so the plain player model and the YSM models raise the arm. Added 2026-12-29.
  - **DRAW** — START on `c2s_player_draw_gun` when the newly held item is a TACZ gun, 400 ms (TACZ's default draw time; the Bridge has no per-gun draw data). No END.

## Client rules (TACZ)

- Ignore unknown versions. Always skip trailing bytes, so later versions can append fields.
- Ignore packets for the local player.
- **START:** the local start time = now − (`elapsedMs` + half of this client's player-list latency), clamped to the duration. A repeated START with the same sequence never restarts the action. A newer sequence replaces the old action.
- **END:** clears the action only if its sequence still matches, so a late END can't cancel a newer action.
- After the first timeline packet on a connection, legacy remote markers (`markRemote` from `s2c_gun_reload` / `s2c_gun_shoot` / `s2c_gun_melee`) are ignored for that connection. The legacy packets still drive TACZ events such as sounds and shell ejection. The flag is reset on disconnect.
- Gun switch, death and entity removal still clear an action locally (`YsmActionBridge.active`).
- **AIM and DRAW** are kept apart from the action slot (`YsmActionBridge.markAimTimeline` / `endAimTimeline` / `markDrawTimeline`, read with `isAiming` / `isDrawing`).
  - AIM is bound to the gun held at START and clears on its END, a gun switch, death, removal, a DRAW, or after a 60 s safety limit.
  - DRAW is not bound to a gun, because the equipment update may arrive after the packet. It runs for its duration.
  - The local player marks its own DRAW (`markLocalDraw`, put-away plus the gun's own `draw_time`). OpenYSM reads the local aim from `IClientPlayerGunOperator.isAim()`.

OpenYSM starts any non-fire action seen more than 50 ms after its back-dated start at that playhead (`setNextAnimationStartTick`). On observers this compensates the network delay, so the body animation ends together with the server's reload.

## Compatibility

| Server Bridge | Client TACZ | Result |
|---|---|---|
| with timeline | with timeline | Authoritative timeline. Legacy markers are ignored |
| with timeline | older | The client never registered the channel, so Paper doesn't send it. Legacy behaviour |
| older | with timeline | No timeline packets. The 2026-11-13 client fallback is used (per-gun reload estimate, restart per action) |

New Bridge with old client, and old Bridge with new client, are both safe. Even so, deploy them together as one release set, as `COMPATIBILITY_MATRIX.md` requires for any protocol change. Each Fabric receiver uses one of Paper's 128 registered-channel slots per player; this adds one.

## Known gaps

- An observer who comes into range during an action gets no START, so they see nothing until the next action. A tracking-start snapshot would be the v2 candidate.
- FIRE and MELEE durations are nominal values that match the client markers, not animation-asset lengths. The asset length stays client-side; compare `animLengthMs` against `bridgeDurationMs` in the `[YsmTaczDiag]` lines.
- AIM has no snapshot either: an observer who comes into range while someone holds aim sees them unscoped until the next aim change. TACZ's client rate-limits aim packets to one per 50 ms, so a very quick aim on/off can lose the "off". Observers then keep the aim pose until the next aim, gun switch or the 60 s limit.
- DRAW uses TACZ's default 400 ms for every gun on observers.
- One-way latency is estimated as half the smoothed player-list RTT. The `bridgeMark ... backdatedMs=` diagnostic line shows the value used.
