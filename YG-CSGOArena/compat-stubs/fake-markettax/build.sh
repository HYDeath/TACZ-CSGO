#!/bin/sh
# Builds YG-MarketTax-TESTFAKE.jar next to this script. Test server only; see README.md.
set -e
cd "$(dirname "$0")"
API=$(find "$HOME/.gradle/caches/modules-2/files-2.1/io.papermc.paper/paper-api" -name "paper-api-*.jar" ! -name "*sources*" | sort | tail -1)
[ -n "$API" ] || { echo "paper-api jar not found in the Gradle cache; run ./gradlew compileJava in YG-CSGOArena first" >&2; exit 1; }
# paper-api's public types extend Adventure and Guava types, so javac needs those jars too.
CP="$API"
for dep in net.kyori com.google.guava net.md-5 org.jspecify; do
    for jar in $(find "$HOME/.gradle/caches/modules-2/files-2.1/$dep" -name "*.jar" ! -name "*sources*" 2>/dev/null); do
        CP="$CP:$jar"
    done
done
rm -rf out && mkdir -p out
javac --release 21 -proc:none -cp "$CP" -d out \
    ../markettax/cn/yaoguang/markettax/api/*.java \
    src/cn/yaoguang/markettax/testfake/FakeMarketTaxPlugin.java
cp plugin.yml out/
jar --create --file YG-MarketTax-TESTFAKE.jar -C out .
rm -rf out
echo "built $(pwd)/YG-MarketTax-TESTFAKE.jar"
