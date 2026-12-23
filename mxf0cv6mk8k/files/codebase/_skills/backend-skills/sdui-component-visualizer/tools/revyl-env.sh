#!/usr/bin/env bash
# Shared defaults for the Revyl preview scripts. Source, do not execute.

DEFAULT_REVYL_ANDROID_APP_ID="2a1f106c-5174-4c4c-b55d-00d293148463"
DEFAULT_REVYL_IOS_APP_ID="6c0f85e0-4992-47f6-a022-4a2ae12dd3cc"

if [[ -d "${HOME}/.revyl/bin" ]]; then
  PATH="${HOME}/.revyl/bin:${PATH}"
fi

revyl_app_id_var() {
  case "$1" in
  android) echo "SDUI_REVYL_ANDROID_APP_ID" ;;
  ios) echo "SDUI_REVYL_IOS_APP_ID" ;;
  esac
}

revyl_app_id() {
  case "$1" in
  android) echo "${SDUI_REVYL_ANDROID_APP_ID:-${DEFAULT_REVYL_ANDROID_APP_ID}}" ;;
  ios) echo "${SDUI_REVYL_IOS_APP_ID:-${DEFAULT_REVYL_IOS_APP_ID}}" ;;
  esac
}

find_headless_chrome() {
  local candidate
  for candidate in "${CHROME_BIN-}" google-chrome google-chrome-stable chromium chromium-browser \
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"; do
    if [[ -n ${candidate} ]] && command -v "${candidate}" >/dev/null 2>&1; then
      command -v "${candidate}"
      return 0
    fi
  done
  return 1
}

json_field() {
  python3 -c 'import json,sys
data = json.load(sys.stdin)
for key in sys.argv[1].split("."):
    data = data.get(key) if isinstance(data, dict) else None
print("" if data is None else data, end="")' "$1"
}

publish_screenshot() {
  local file="$1"
  local session_id="$2"
  local published
  published="$(revyl session publish "${file}" --session "${session_id}" --json 2>/dev/null)" || return 1
  printf '%s' "${published}" | json_field public_url
}

# Print every label on the device screen, one per line (iOS accessibility JSON
# or Android UI XML). Prints nothing when the dump fails.
device_texts() {
  revyl device hierarchy --session-id "$1" 2>/dev/null | python3 -c 'import json, re, sys
raw = sys.stdin.read()
out = []
if raw.lstrip().startswith("<"):
    for attr in ("text", "content-desc"):
        out += [m for m in re.findall(attr + r"=\"([^\"]+)\"", raw)]
else:
    try:
        stack = [json.loads(raw)]
    except ValueError:
        stack = []
    while stack:
        node = stack.pop(0)
        if isinstance(node, list):
            stack = node + stack
        elif isinstance(node, dict):
            out += [node[k] for k in ("AXLabel", "AXValue") if isinstance(node.get(k), str) and node[k]]
            stack = (node.get("children") or []) + stack
print("\n".join(out))' || true
}

# Print the error the SDUI viewer shows on screen, or nothing. On iOS the viewer's
# error view is the warning-triangle image followed by its message, so payload
# text that happens to read "Warning" is not mistaken for it. On Android the
# viewer's error title is the exact label "Rendering Error" (it has no identifier).
device_viewer_error() {
  local session="$1" platform="$2"
  if [[ ${platform} == "android" ]]; then
    device_texts "${session}" | grep -E -m1 '^Rendering Error$|^Failed to decode faire-sdui://render payload' || true
    return 0
  fi
  revyl device hierarchy --session-id "${session}" 2>/dev/null | python3 -c 'import json, sys
try:
    stack = [json.loads(sys.stdin.read())]
except ValueError:
    stack = []
labels = []
while stack:
    node = stack.pop(0)
    if isinstance(node, list):
        stack = node + stack
    elif isinstance(node, dict):
        if node.get("AXUniqueId") == "exclamationmark.triangle.fill":
            labels.append(None)
        elif isinstance(node.get("AXLabel"), str) and node["AXLabel"]:
            labels.append(node["AXLabel"])
        stack = (node.get("children") or []) + stack
for index, label in enumerate(labels):
    if label is None:
        message = labels[index + 1] if index + 1 < len(labels) else ""
        print(message or "viewer error")
        break' || true
}
