# TACZProtect

Paid TACZ gun-damage protection for Paper/Folia 1.21.x on Java 21.

This artifact targets the Paper API and Folia schedulers. It is not a Mohist/Forge hybrid jar and no Mohist compatibility is claimed.

## Build

Run `./gradlew clean test shadowJar`. The deployable jar is `build/libs/tacz-protect-folia-1.0.0.jar`; it contains the relocated SQLite JDBC driver. Vault and PlayerPoints remain optional compile/runtime integrations and are not bundled.

## Deploy

1. Install Java 21 and a matching Paper/Folia 1.21.x server.
2. Put the shadow jar in `plugins/`.
3. For `payment.provider: vault`, install Vault plus an economy provider. For `playerpoints`, install PlayerPoints. Use `none` only for free protection.
4. Start once, validate `plugins/YG-TACZProtect/config.yml`, then restart.
5. Back up `plugins/TACZProtect/taczprotect.db` while the server is stopped or with a SQLite-aware backup tool.

Startup validates pricing, duration, provider and renewal timing. A configured missing provider stops enable instead of silently granting or charging incorrectly.

## Operations

`payment_ledger` uses `PREPARED`, `CHARGED`, `APPLIED`, `REFUNDED`, and `RECONCILE`. On restart, matching charged entitlements are recovered as applied; ambiguous charged records are moved to `RECONCILE` and logged for operator review. Do not delete reconciliation rows until the external economy and entitlement have been compared.

Automatic renewal checks eligible records on the configured interval and uses a stable key derived from player UUID and prior expiry, so retries converge on the same ledger operation.
