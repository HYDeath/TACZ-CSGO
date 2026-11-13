# fake-markettax (test server only)

YG-CSGOArena refuses to start any match without YG-MarketTax: every no-stake match reserves an
official reward pool from the treasury first. The test server has no treasury, so this plugin
registers the three services Arena looks up (`TreasuryActivityApi`, `PlayerStakeApi`,
`AltEligibilityApi`), answers every call with success and logs it. No currency exists.

It carries the name `YG-MarketTax` so Arena detects it. **Never put this jar on a server that has,
or should have, the real YG-MarketTax.** The jar is named `YG-MarketTax-TESTFAKE.jar` for that reason.

It is built against the stand-in API in `../markettax`, so it only matches an Arena jar built
against the same stand-ins (the default when `-PmarketTaxApiJar` is not given).

Build (from `YG-CSGOArena/`):

    ./compat-stubs/fake-markettax/build.sh
