# TACZProtect

Paid TACZ gun-damage protection for Paper/Folia **26.3** (built against `paper-api 26.3.build.249-stable`) on **Java 25**.

This artifact targets the Paper API and Folia schedulers. It is not a Mohist/Forge hybrid jar and no Mohist compatibility is claimed.

## Build

Requires JDK 25 (Gradle toolchains pick it up). Everything resolves from public repositories:

```bash
./gradlew build
```

The deployable jar is `build/libs/YG-TACZProtect-1.0.0.jar`; it contains the relocated SQLite JDBC driver. Vault and PlayerPoints remain optional runtime integrations and are not bundled.

Optional Gradle properties:

| Property | Effect |
| --- | --- |
| `-PserverApiJar=<jar>` | Compile against a local server API jar (e.g. a self-built Folia fork) instead of `paper-api`. Ignored when the file does not exist. |
| `-PpaperApiVersion=<v>` | Use another `io.papermc.paper:paper-api` version. |
| `-PoutputDir=<dir>` | After `build`, copy the plugin jar into `<dir>`. |
| `-PasciiBuildDir=<dir>` | Windows workaround: put build output under an ASCII path when the checkout path is non-ASCII (zh-CN Windows decodes Gradle's test `@argfile` as GBK). |

On some Windows hosts the Gradle daemon fails with "Unable to establish loopback connection"; set `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:\gtmp` (any short ASCII directory that exists) before running `gradlew.bat`.

## Deploy

1. Install Java 25 and a matching Paper/Folia 26.3 server.
2. Put the plugin jar in `plugins/`.
3. For `payment.provider: vault`, install Vault plus an economy provider. For `playerpoints`, install PlayerPoints (the price must then be a whole number of points). Use `none` only for free protection.
4. Start once, validate `plugins/YG-TACZProtect/config.yml`, then restart.
5. Back up `plugins/YG-TACZProtect/taczprotect.db` (plus its `-wal`/`-shm` files) while the server is stopped, or with a SQLite-aware backup tool.

Startup validates pricing, duration, provider and renewal timing (`renewal.window-hours` must be shorter than `protection.term-days`). A configured missing provider stops enable instead of silently granting or charging incorrectly.

## Commands

`/taczprotect buy|renew` charges the configured price and extends protection by one term. `status` shows the current state, `pause`/`resume` switch protection off and on without moving the expiry, and `renew auto` toggles automatic renewal (requires an existing protection record).

## Operations

`payment_ledger` uses `PREPARED`, `PROCESSING`, `CHARGED`, `APPLIED`, `FAILED`, `REFUNDED`, and `RECONCILE`. `FAILED` means the provider rejected the charge (e.g. insufficient funds) and nothing was taken; the same operation may be retried. On restart, matching charged entitlements are recovered as applied; ambiguous records are moved to `RECONCILE` and logged for operator review. Do not delete reconciliation rows until the external economy and entitlement have been compared.

Automatic renewal checks eligible records on the configured interval and uses a stable key derived from player UUID and prior expiry, so retries converge on the same ledger operation.
