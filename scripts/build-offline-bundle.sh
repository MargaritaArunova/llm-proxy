#!/usr/bin/env bash
# Сборка офлайн-комплекта поставки для Astra Linux x86_64:
#   llm-proxy.jar + вложенная Temurin JRE 21 + deploy/ + docs/ + README.md + SHA256SUMS
# На целевой машине интернет не нужен.
# Для сборки без скачивания JRE задайте JRE_ARCHIVE=/path/to/OpenJDK21U-jre_x64_linux_hotspot_*.tar.gz
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${VERSION:-1.0.0}"
NAME="llm-proxy-offline-${VERSION}"
DIST_DIR="$ROOT_DIR/dist"
BUNDLE_DIR="$DIST_DIR/$NAME"
JAR_SRC="${JAR_PATH:-$ROOT_DIR/build/libs/llm-proxy.jar}"
JRE_ARCHIVE="${JRE_ARCHIVE:-}"
JRE_URL="https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.5%2B11/OpenJDK21U-jre_x64_linux_hotspot_21.0.5_11.tar.gz"
JRE_CACHE="$ROOT_DIR/build/jre-cache/OpenJDK21U-jre_x64_linux_hotspot_21.0.5_11.tar.gz"

if [ ! -f "$JAR_SRC" ]; then
    echo "Не найден $JAR_SRC. Сначала выполните: ./gradlew bootJar" >&2
    exit 1
fi

if [ -z "$JRE_ARCHIVE" ]; then
    JRE_ARCHIVE="$JRE_CACHE"
    if [ ! -f "$JRE_ARCHIVE" ]; then
        echo "Скачивание Temurin JRE 21 x64..."
        mkdir -p "$(dirname "$JRE_ARCHIVE")"
        curl -fsSL "$JRE_URL" -o "$JRE_ARCHIVE"
    fi
fi
[ -f "$JRE_ARCHIVE" ] || { echo "Не найден архив JRE: $JRE_ARCHIVE" >&2; exit 1; }

rm -rf "$BUNDLE_DIR"
mkdir -p "$BUNDLE_DIR/jre" "$BUNDLE_DIR/deploy"
cp "$JAR_SRC" "$BUNDLE_DIR/llm-proxy.jar"
tar -xzf "$JRE_ARCHIVE" -C "$BUNDLE_DIR/jre" --strip-components=1
[ -x "$BUNDLE_DIR/jre/bin/java" ] || { echo "В архиве JRE нет bin/java" >&2; exit 1; }

cp "$ROOT_DIR/deploy/llm-proxy.service" "$BUNDLE_DIR/deploy/"
cp "$ROOT_DIR/deploy/llm-proxy.env.example" "$BUNDLE_DIR/deploy/"
cp "$ROOT_DIR/deploy/install.sh" "$BUNDLE_DIR/deploy/"
cp "$ROOT_DIR/deploy/uninstall.sh" "$BUNDLE_DIR/deploy/"
chmod +x "$BUNDLE_DIR/deploy/install.sh" "$BUNDLE_DIR/deploy/uninstall.sh"
[ -f "$ROOT_DIR/README.md" ] && cp "$ROOT_DIR/README.md" "$BUNDLE_DIR/"
if [ -d "$ROOT_DIR/docs" ]; then
    cp -a "$ROOT_DIR/docs" "$BUNDLE_DIR/docs"
fi

(
    cd "$BUNDLE_DIR"
    find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
)

ARCHIVE="$DIST_DIR/$NAME.tar.gz"
tar -czf "$ARCHIVE" -C "$DIST_DIR" "$NAME"
echo "Комплект: $BUNDLE_DIR"
echo "Архив:    $ARCHIVE"
echo "Проверка целостности на стенде после распаковки: sha256sum -c SHA256SUMS"
