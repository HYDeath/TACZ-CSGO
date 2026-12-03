#!/usr/bin/env bash
# Builds every subproject in dependency order and collects the release jars into dist/.
#
#   ./build-all.sh                 build and test everything
#   ./build-all.sh --skip-tests    assemble only
#   ./build-all.sh --skip-clients  server plugins only (the client mods take the longest)
#
# Extra arguments after `--` are passed to every Gradle call, e.g. `-- -PmarketTaxApiJar=/path/api.jar`.
set -euo pipefail

cd "$(dirname "$0")"
root="$(pwd)"

task="build"
clients=1
gradle_args=()
while [[ $# -gt 0 ]]; do
    case "$1" in
        --skip-tests)   task="assemble" ;;
        --skip-clients) clients=0 ;;
        --)             shift; gradle_args=("$@"); break ;;
        -h|--help)      sed -n '2,9p' "$0"; exit 0 ;;
        *)              echo "unknown option: $1" >&2; exit 2 ;;
    esac
    shift
done

run() {
    local dir="$1"
    echo
    echo "==> $dir: ./gradlew $task"
    (cd "$root/$dir" && ./gradlew "$task" --no-daemon ${gradle_args[@]+"${gradle_args[@]}"})
}

# The Bridge compiles against the arena plugin's jar, so the arena goes first.
run YG-CSGOArena
run TACZ-Server-Bridge
run TACZ-Folia-Plugin
if [[ $clients -eq 1 ]]; then
    run TACZ-Refabricated-26.3
    run TACZ-Refabricated-26.1.2
fi

rm -rf "$root/dist"
mkdir -p "$root/dist"
collect() {
    local dir="$1" pattern="$2"
    find "$root/$dir/build/libs" -maxdepth 1 -name "$pattern" ! -name '*-sources.jar' -exec cp {} "$root/dist/" \;
}
collect YG-CSGOArena 'YG-CSGOArena-*.jar'
collect TACZ-Server-Bridge 'YG-TACZServerBridge-*.jar'
collect TACZ-Folia-Plugin 'YG-TACZProtect-*.jar'
if [[ $clients -eq 1 ]]; then
    collect TACZ-Refabricated-26.3 'TACZ-Refabricated-*.jar'
    collect TACZ-Refabricated-26.1.2 'TACZ-Refabricated-*.jar'
fi

echo
echo "Jars in dist/:"
ls -1 "$root/dist"
