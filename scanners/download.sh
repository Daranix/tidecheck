#!/bin/sh
# Downloads and verifies the pinned scanner binaries at image build time.
# Usage: download.sh <amd64|arm64> <destination-root>
# Nothing is downloaded at container runtime.
set -e -u

if [ "$#" -ne 2 ]; then
  echo "usage: $0 <amd64|arm64> <destination-root>" >&2
  exit 2
fi

ARCH="$1"
DEST="$2"
SOURCE_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)

# shellcheck source=versions.env
. "$SOURCE_DIR/versions.env"

case "$ARCH" in
  amd64|arm64) ;;
  *)
    echo "unsupported architecture: $ARCH" >&2
    exit 2
    ;;
esac

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT HUP INT TERM

while IFS='|' read -r row_arch name asset expected; do
  case "$row_arch" in
    ''|\#*) continue ;;
  esac
  [ "$row_arch" = "$ARCH" ] || continue

  case "$name" in
    trivy)  repo=aquasecurity/trivy;    version=$TRIVY_VERSION ;;
    grype)  repo=anchore/grype;         version=$GRYPE_VERSION ;;
    syft)   repo=anchore/syft;          version=$SYFT_VERSION ;;
    dockle) repo=goodwithtech/dockle;   version=$DOCKLE_VERSION ;;
    *)
      echo "unknown scanner in manifest: $name" >&2
      exit 1
      ;;
  esac

  url="https://github.com/$repo/releases/download/v$version/$asset"
  curl -fsSL --retry 3 --connect-timeout 15 -o "$WORK/$asset" "$url"

  actual=$(sha256sum "$WORK/$asset" | cut -d ' ' -f 1)
  if [ "$actual" != "$expected" ]; then
    echo "checksum mismatch for $asset: expected $expected, got $actual" >&2
    exit 1
  fi

  tar -xzf "$WORK/$asset" -C "$WORK" "$name"
  mkdir -p "$DEST/$ARCH"
  cp "$WORK/$name" "$DEST/$ARCH/$name"
  chmod 0755 "$DEST/$ARCH/$name"
  echo "installed $name $version ($ARCH)"
done < "$SOURCE_DIR/checksums-sha256.txt"
