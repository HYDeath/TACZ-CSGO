# compat-stubs

Compile-only stand-ins for optional plugin APIs whose jars are not in this repository.

`markettax/` mirrors the part of the YG-MarketTax API that `ServicesMarketTaxBridge` calls. It is
compiled and put on the compile classpath **only** when `-PmarketTaxApiJar=...` does not point at an
existing file, so the project builds and tests on machines without the real jar. Nothing here is
packaged into the plugin jar.

The signatures were inferred from the call sites, not copied from YG-MarketTax. A jar built against
these stubs is for development and tests; build release jars with the real API jar so a signature
drift shows up at compile time instead of as a `NoSuchMethodError` on the server.
