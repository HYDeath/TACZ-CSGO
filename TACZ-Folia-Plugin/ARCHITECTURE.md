# TACZProtect Phase 1 Architecture

The plugin is independent from TACZ binaries. Domain records are immutable. SQLite operations use explicit transactions plus a unique operation key, while `StorageBackend` is the compatibility boundary for a later MySQL backend.

JDBC and payment work run outside Folia region threads. The damage event path reads a concurrent in-memory eligibility snapshot populated at startup and updated only after successful storage transactions. Bukkit world/entity access is scheduled through `FoliaScheduler`; entity messages and reflected damage run on the owning entity scheduler.

`GunDamageClassifier` is the only gun integration boundary. The built-in Paper classifier uses the exact `classifier.damage-types` allowlist. Missing, empty, or invalid lists fall back atomically to `tacz:bullet`, `tacz:bullet_ignore_armor`, `tacz:bullet_void`, and `tacz:bullet_void_ignore_armor`. Only `GUN` may trigger protection; `NOT_GUN` and `UNKNOWN` never do. Missing metadata and classifier failures degrade to `UNKNOWN` without cancelling damage.

For an active paid protection record, a classified hit is always cancelled. Reflection is optional and uses Paper's already-computed final incoming damage exactly once, then applies `protection.final-damage-multiplier` followed by `protection.final-damage-cap`; it does not recompute zones or profiles. Reflected damage is attributed through the Paper damage source's causing entity, scheduled on that player, and protected by a recursion guard. A failed or rejected reflection task never falls back to cross-region entity access.

Payment adapters are optional. Vault also covers CMI Economy through Vault. PlayerPoints is reflection-loaded. A production adapter should add a durable payment ledger/refund workflow before enabling automatic renewal.

## Deployment handoff

- Run the plugin on a supported Paper/Folia server with Java 21 or the version required by the published build. The exact server build must be recorded with each deployment; `folia-supported: true` does not make arbitrary Paper builds equivalent.
- Install the plugin jar and keep its configuration and SQLite database under the server's normal plugin data directory. Back up both before upgrades or rollback; never copy a live SQLite file while a transaction is in progress.
- Vault and PlayerPoints are optional integrations. If either dependency is absent, the corresponding payment path must remain disabled and the server must continue to load without the adapter.
- The server-side canonical resource source is `CSGO专属/Server/tacz`; the Fabric mod's bundled resources are a separate client/build input. Do not delete or replace either source based only on matching filenames.
- This plugin does not load TACZ binaries and does not provide client rendering, YSM animation, gun-pack, or resource-pack behavior. Those changes require separate TACZ/OpenYSM deployment artifacts.

## Threading and rollback checklist

1. Confirm the Folia/Paper version, Java version, plugin jar hash, configuration revision, and database backup before enabling the plugin.
2. Verify that entity work is scheduled on the owning entity scheduler, region work on the owning region scheduler, and JDBC/payment work on the async scheduler.
3. Test one supported TACZ damage type, one non-gun damage type, one unknown/missing type, and a missing optional payment dependency. `UNKNOWN` must leave damage unchanged.
4. On rollback, stop the server, restore the previous jar and configuration, and restore the database only when the backup belongs to the same schema revision. Do not mix a newer database with an older jar without a migration check.
5. Record startup logs, classifier verdicts, scheduler failures, and the final artifact hashes as the handoff evidence.

The `1/openysm-folia-bridge` and other Folia implementations in this repository are references only; they are not drop-in replacements for this plugin's native scheduler and classifier boundaries.
