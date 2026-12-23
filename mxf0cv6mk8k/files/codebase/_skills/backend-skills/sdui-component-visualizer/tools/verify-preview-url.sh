#!/usr/bin/env bash
# Verify that every payload_gzip in a preview URL, markdown blob, or raw
# encoding still gunzips to JSON. Use this on the web URL and on each app
# deep link file written by preview-revyl.sh before presenting links.
#
# Usage:
#   verify-preview-url.sh <url-or-markdown-or-payload_gzip>
#   verify-preview-url.sh <file-containing-the-url>
#
# Exit 0 if every encoding roundtrips. Exit 1 otherwise.
# Invalid gzip leaves the web editor empty and the app SDUI viewer blank.

set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: $(basename "$0") <url-or-markdown-or-payload_gzip-or-file>" >&2
  exit 1
fi

INPUT="$1"

python3 - "${INPUT}" <<'PYTHON'
import base64
import gzip
import json
import re
import sys
from pathlib import Path
from urllib.parse import unquote

raw = sys.argv[1]
text = raw
if len(raw) <= 4096:
    try:
        candidate = Path(raw)
        if candidate.is_file():
            text = candidate.read_text()
    except OSError:
        text = raw

decoded = text
while True:
    next_decoded = unquote(decoded)
    if next_decoded == decoded:
        break
    decoded = next_decoded

payloads = list(dict.fromkeys(re.findall(r'payload_gzip=([A-Za-z0-9\-_]+)', decoded)))
if not payloads:
    stripped = text.strip()
    if stripped:
        payloads = [stripped]

if not payloads:
    raise SystemExit('no payload_gzip value found')

for index, encoded in enumerate(payloads, start=1):
    padding = '=' * ((4 - (len(encoded) % 4)) % 4)
    try:
        decompressed = gzip.decompress(base64.urlsafe_b64decode(encoded + padding))
    except Exception as exc:
        raise SystemExit(
            f'payload_gzip[{index}/{len(payloads)}] is not valid '
            f'base64url(gzip(...)): {exc}\n'
            'Invalid gzip does not render. Re-run encode-payload.py and pass '
            '--encoded into the preview scripts.'
        ) from exc

    try:
        parsed = json.loads(decompressed)
    except json.JSONDecodeError as exc:
        raise SystemExit(
            f'payload_gzip[{index}/{len(payloads)}] gunzip succeeded but JSON '
            f'is invalid: {exc}'
        ) from exc

    if not isinstance(parsed, dict):
        raise SystemExit(
            f'payload_gzip[{index}/{len(payloads)}] decoded payload is not a '
            'JSON object'
        )

    print(
        f'ok {index}/{len(payloads)} bytes={len(decompressed)} '
        f'keys={",".join(re.sub(r"[\x00-\x1f\x7f-\x9f]", "", k) for k in list(parsed)[:8])}'
    )
PYTHON
