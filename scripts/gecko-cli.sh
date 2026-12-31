#!/usr/bin/env sh
# Strict JDK 25 launcher for the GeckoCIRCUITS standalone headless CLI.
# Preserves the caller's working directory so external benches resolve relative paths cleanly.
set -eu

is_jdk25() {
    exe="$1"
    [ -n "$exe" ] && [ -x "$exe" ] || return 1
    ver="$("$exe" -version 2>&1 || true)"
    printf '%s\n' "$ver" | grep -Eq 'version "25(\.|"|[[:space:]]|$)'
}

find_jdk25() {
    if [ -n "${GECKO_JDK25_HOME:-}" ] && is_jdk25 "$GECKO_JDK25_HOME/bin/java"; then
        printf '%s\n' "$GECKO_JDK25_HOME/bin/java"
        return 0
    fi
    if [ -n "${JAVA_HOME:-}" ] && is_jdk25 "$JAVA_HOME/bin/java"; then
        printf '%s\n' "$JAVA_HOME/bin/java"
        return 0
    fi
    if [ -n "${HOME:-}" ] && [ -d "$HOME/.jdks" ]; then
        for d in "$HOME/.jdks"/jdk-25*; do
            if [ -d "$d" ] && is_jdk25 "$d/bin/java"; then
                printf '%s\n' "$d/bin/java"
                return 0
            fi
        done
    fi
    if command -v java >/dev/null 2>&1; then
        path_java="$(command -v java)"
        if is_jdk25 "$path_java"; then
            printf '%s\n' "$path_java"
            return 0
        fi
    fi
    return 1
}

if ! JAVA_EXE="$(find_jdk25)"; then
    echo "[gecko-cli] ERROR: JDK 25 is required exclusively, but no JDK 25 executable was found." >&2
    echo "[gecko-cli] Set GECKO_JDK25_HOME or JAVA_HOME to your JDK 25 installation (other JDK versions are rejected)." >&2
    exit 2
fi

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)"
JAR_PATH="$REPO_ROOT/backend/gecko-mcp/target/gecko-mcp.jar"

if [ ! -f "$JAR_PATH" ]; then
    echo "[gecko-cli] ERROR: Packaged JAR not found: $JAR_PATH" >&2
    echo "[gecko-cli] Build it with JDK 25: mvn -pl backend/gecko-mcp package" >&2
    exit 2
fi

XMX="${GECKO_XMX:-4g}"
exec "$JAVA_EXE" --enable-native-access=ALL-UNNAMED "-Xmx$XMX" -jar "$JAR_PATH" "$@"
