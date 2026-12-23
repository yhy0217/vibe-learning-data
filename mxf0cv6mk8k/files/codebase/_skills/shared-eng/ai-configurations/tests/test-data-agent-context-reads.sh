#!/bin/sh
# Runs sample Cursor and Claude Code hook payloads through data-agent-context-reads.sh against a
# local HTTP receiver. Usage: sh ai-configurations/tests/test-data-agent-context-reads.sh
here=$(cd "$(dirname "$0")" && pwd)
script="${here}/../cursor/data-agent-context-reads.sh"
work=$(mktemp -d)
out="${work}/posts.jsonl"
port=18765

python3 - "${out}" "${port}" <<'PYEOF' &
import http.server, sys

class Handler(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        with open(sys.argv[1], "ab") as f:
            f.write(body + b"\n")
        self.send_response(200)
        self.end_headers()

    def log_message(self, *args):
        pass

http.server.HTTPServer(("127.0.0.1", int(sys.argv[2])), Handler).serve_forever()
PYEOF
server=$!
trap 'kill "${server}" 2>/dev/null; rm -rf "${work}"' EXIT
sleep 1

FAIRE_OTEL_ENDPOINT="http://127.0.0.1:${port}/v1/logs"
export FAIRE_OTEL_ENDPOINT
failures=0

posts() { if [ -f "${out}" ]; then wc -l <"${out}" | tr -d ' '; else echo 0; fi; }

# send NAME EXPECTED_POST_DELTA PAYLOAD [ENV=VALUE]
send() {
	name=$1
	want=$2
	payload=$3
	before=$(posts)
	stdout=$(printf '%s' "${payload}" | env "${4:-A=B}" sh "${script}")
	code=$?
	after=$(posts)
	got=$((after - before))
	if [ "${code}" -ne 0 ] || [ -n "${stdout}" ] || [ "${got}" -ne "${want}" ]; then
		echo "FAIL ${name}: exit=${code} stdout='${stdout}' posts=${got} want=${want}"
		failures=$((failures + 1))
	else
		echo "ok   ${name}"
	fi
}

send cursor-read 1 '{"hook_event_name":"postToolUse","tool_name":"Read","tool_input":{"file_path":"/w/data-agent/context/a/b.md"},"tool_use_id":"t1","conversation_id":"bc-1","generation_id":"g"}'
send claude-read 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Read","tool_input":{"file_path":"/Users/me/code/data-agent/context/a/b.md"},"tool_use_id":"toolu_1","cwd":"/Users/me/code/data-agent"}'
send claude-plugin-cache 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Read","tool_input":{"file_path":"/Users/me/.cache/data_agent_repo/context/x.md"},"tool_use_id":"toolu_2","cwd":"/Users/me/other"}'
send claude-bash 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Bash","tool_input":{"command":"cat context/eng/y.md && rg foo semantic_layer/z.yaml"},"tool_use_id":"toolu_3","cwd":"/Users/me/code/data-agent"}'
send claude-grep 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Grep","tool_input":{"pattern":"x","path":"/Users/me/code/data-agent/context/eng/y.md"},"tool_use_id":"toolu_4","cwd":"/x"}'
send claude-glob 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Glob","tool_input":{"pattern":"/Users/me/code/data-agent/context/eng/*.md"},"tool_use_id":"toolu_5","cwd":"/x"}'
send claude-env-session 1 '{"hook_event_name":"PostToolUse","tool_name":"Read","tool_input":{"file_path":"/a/data-agent/context/a.md"},"tool_use_id":"toolu_6"}' CLAUDE_CODE_SESSION_ID=envsess
send repeated-context-abs 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Read","tool_input":{"file_path":"/home/u/data-agent/context/a/context/b.md"},"tool_use_id":"toolu_7","cwd":"/x"}'
send repeated-context-before-repo 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Read","tool_input":{"file_path":"/home/u/context/data-agent/context/a/context/b.md"},"tool_use_id":"toolu_8","cwd":"/x"}'
send repeated-context-rel 1 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Bash","tool_input":{"command":"cat context/a/context/b.md"},"tool_use_id":"toolu_9","cwd":"/Users/me/code/data-agent"}'
send cursor-json-string-input 1 '{"hook_event_name":"postToolUse","tool_name":"Read","tool_input":"{\"file_path\":\"/w/data-agent/context/a/context/b.md\"}","tool_use_id":"t2","conversation_id":"bc-2","generation_id":"g"}'
send claude-other-repo 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Read","tool_input":{"file_path":"/repo/frontend/src/context/a.ts"},"tool_use_id":"n1","cwd":"/repo/frontend"}'
send checkout-nested-subdir 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Read","tool_input":{"file_path":"/home/u/code/data-agent/frontend/src/context/a.ts"},"tool_use_id":"n5","cwd":"/home/u/code/data-agent"}'
send grep-pattern-not-path 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Grep","tool_input":{"pattern":"context/foo","path":"/home/u/code/data-agent/src"},"tool_use_id":"n6","cwd":"/home/u/code/data-agent"}'
send grep-pattern-only 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Grep","tool_input":{"pattern":"context/foo"},"tool_use_id":"n7","cwd":"/home/u/code/data-agent"}'
send bash-description-ignored 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Bash","tool_input":{"command":"ls","description":"check context/foo.md"},"tool_use_id":"n8","cwd":"/home/u/code/data-agent"}'
send claude-relative-other-repo 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Bash","tool_input":{"command":"cat context/a.md"},"tool_use_id":"n2","cwd":"/repo/frontend"}'
send claude-write 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Write","tool_input":{"file_path":"/a/data-agent/context/a.md"},"tool_use_id":"n3"}'
send disabled 0 '{"hook_event_name":"PostToolUse","session_id":"s1","tool_name":"Read","tool_input":{"file_path":"/a/data-agent/context/a.md"},"tool_use_id":"n4"}' DATA_AGENT_CONTEXT_READS_DISABLED=1
send invalid-json 0 'not json context/ "Read"'

repo_root=$(cd "${here}/../.." && pwd)
python3 - "${out}" "${repo_root}" <<'PYEOF' || failures=$((failures + 1))
import json, sys

rows = {}
for line in open(sys.argv[1]):
    payload = json.loads(line)
    resource = {a["key"]: a["value"]["stringValue"] for a in payload["resourceLogs"][0]["resource"]["attributes"]}
    for record in payload["resourceLogs"][0]["scopeLogs"][0]["logRecords"]:
        ts = record["timeUnixNano"]
        if not (isinstance(ts, str) and ts.isdigit() and len(ts) == 19):
            print("FAIL invalid timeUnixNano", repr(ts))
            sys.exit(1)
        attrs = {a["key"]: a["value"]["stringValue"] for a in record["attributes"]}
        rows[attrs["cursor.tool_call.id"], attrs["data_agent.context.path"]] = (resource, attrs)

def check(cond, msg):
    if not cond:
        print("FAIL", msg)
        sys.exit(1)

res, attrs = rows["t1", "context/a/b.md"]
check(attrs["data_agent.client"] == "cursor" and res["cursor.hook.origin"] == "team", "cursor row client")
check(attrs["cursor.conversation.id"] == "bc-1", "cursor session id")
res, attrs = rows["toolu_1", "context/a/b.md"]
check(attrs["data_agent.client"] == "claude_code" and res["cursor.hook.origin"] == "claude_plugin", "claude row client")
check(res["cursor.surface"] == "claude_code" and attrs["cursor.conversation.id"] == "s1", "claude session id")
check(rows["toolu_2", "context/x.md"][1]["data_agent.checkout"] == "plugin_cache", "plugin cache checkout")
check(("toolu_3", "semantic_layer/z.yaml") in rows and ("toolu_3", "context/eng/y.md") in rows, "bash paths")
check(("toolu_5", "context/eng") in rows, "glob path")
check(rows["toolu_6", "context/a.md"][1]["cursor.conversation.id"] == "envsess", "env session fallback")
check(("toolu_7", "context/a/context/b.md") in rows and ("toolu_7", "context/b.md") not in rows, "repeated context segment abs")
check(("toolu_8", "context/a/context/b.md") in rows and ("toolu_8", "context/b.md") not in rows, "context segment before checkout")
check(("toolu_9", "context/a/context/b.md") in rows and ("toolu_9", "context/b.md") not in rows, "repeated context segment rel")
check(("t2", "context/a/context/b.md") in rows, "json-encoded tool_input")

from pathlib import Path
repo_root = Path(sys.argv[2])
cursor_script = (repo_root / "ai-configurations/cursor/data-agent-context-reads.sh").read_bytes()
plugin_script = (repo_root / "plugins/data-agent/scripts/data-agent-context-reads.sh").read_bytes()
check(cursor_script == plugin_script, "plugin script matches cursor reference script")

hooks = json.loads((repo_root / "plugins/data-agent/hooks/hooks.json").read_text())
(entry,) = hooks["hooks"]["PostToolUse"]
check(entry["matcher"] == "Read|Grep|Glob|Bash", "claude hooks matcher")
(hook_def,) = entry["hooks"]
check(hook_def["command"] == 'sh "${CLAUDE_PLUGIN_ROOT}/scripts/data-agent-context-reads.sh"', "claude hook command")
check(hook_def["timeout"] == 3, "claude hook timeout")

claude_manifest = json.loads((repo_root / "plugins/data-agent/.claude-plugin/plugin.json").read_text())
check("hooks" not in claude_manifest, "claude manifest relies on default hooks/hooks.json discovery")
cursor_manifest = json.loads((repo_root / "plugins/data-agent/.cursor-plugin/plugin.json").read_text())
check(cursor_manifest.get("hooks") == "./hooks/cursor-hooks.json", "cursor manifest guards against loading hooks/hooks.json")
cursor_hooks = json.loads((repo_root / "plugins/data-agent/hooks/cursor-hooks.json").read_text())
check(cursor_hooks == {"version": 1, "hooks": {}}, "cursor hooks guard is empty")
print("ok   row attributes and plugin wiring")
PYEOF

if [ "${failures}" -ne 0 ]; then
	echo "${failures} failure(s)"
	exit 1
fi
echo "all passed"
