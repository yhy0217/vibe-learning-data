#!/usr/bin/env bash
# Downloads the pinned pi release binary into $1 and verifies its checksum.
set -euo pipefail

PI_VERSION="1.8.0"
PI_SHA256="acb943e33e71fe6f4db786f869724d3f43fa20dccac5d6b6b7e0d7461831a2f0"
PI_URL="https://github.com/earendil-works/pi/releases/download/v${PI_VERSION}/pi-linux-x64.tar.gz"

dest="${1:?usage: fetch-pi.sh <dest-dir>}"
mkdir -p "${dest}"
archive="${dest}/pi-linux-x64.tar.gz"

curl --fail --location --silent --show-error --retry 3 --output "${archive}" "${PI_URL}"
echo "${PI_SHA256}  ${archive}" | sha256sum --check --strict
tar -xzf "${archive}" -C "${dest}"
"${dest}/pi/pi" --version
