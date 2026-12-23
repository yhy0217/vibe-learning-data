#!/usr/bin/env bats
# Tests for /data-agent sparse clone + TTL refresh.

setup() {
	export TMPDIR_WORKSPACE
	TMPDIR_WORKSPACE="$(mktemp -d)"
}

teardown() {
	rm -rf "$TMPDIR_WORKSPACE"
}

@test "fresh cache is a no-op without fetch but still ensures sparse paths" {
	run bash -c '
    set -e
    export HOME="'"$TMPDIR_WORKSPACE"'"
    CACHE="$HOME/.cache/data_agent_repo"
    mkdir -p "$CACHE/.git" "$CACHE/context" "$HOME/bin"
    touch "$CACHE/.git/HEAD" "$CACHE/.git/data_agent_synced"
    cat > "$HOME/bin/git" <<'"'"'EOF'"'"'
#!/usr/bin/env bash
printf "%s\n" "$*" >> "${HOME}/git-cmds.log"
if [[ $1 == -C ]]; then shift 2; fi
if [[ $1 == rev-parse ]]; then echo 0123456789ab; fi
exit 0
EOF
    chmod +x "$HOME/bin/git"
    export PATH="$HOME/bin:$PATH"
    export DATA_AGENT_REFRESH_SECS=86400
    unset CLAUDE_CODE_SESSION_ID
    export CURSOR_CONVERSATION_ID=bc-cached-1
    bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh"
    grep -q "sparse-checkout set --cone config context" "$HOME/git-cmds.log"
    grep -q "rev-parse --short=12 HEAD" "$HOME/git-cmds.log"
    ! grep -q fetch "$HOME/git-cmds.log"
  '
	[ "$status" -eq 0 ]
	[[ "$output" == "data_agent_sync=cached
data_agent_sha=0123456789ab
data_agent_session=bc-cached-1
data_agent_path=$TMPDIR_WORKSPACE/.cache/data_agent_repo" ]]
}

@test "stale cache fetches and resets" {
	run bash -c '
    set -e
    export HOME="'"$TMPDIR_WORKSPACE"'"
    CACHE="$HOME/.cache/data_agent_repo"
    mkdir -p "$CACHE/.git" "$CACHE/context" "$HOME/bin"
    touch "$CACHE/.git/HEAD" "$CACHE/.git/data_agent_synced"
    touch -d "2 days ago" "$CACHE/.git/data_agent_synced" 2>/dev/null || \
      touch -t 202001010000 "$CACHE/.git/data_agent_synced"
    cat > "$HOME/bin/git" <<'"'"'EOF'"'"'
#!/usr/bin/env bash
printf "%s\n" "$*" >> "${HOME}/git-cmds.log"
if [[ $1 == -C ]]; then shift 2; fi
case "${1:-}" in
  fetch)
    exit 0
    ;;
  symbolic-ref) exit 1 ;;
  *) exit 0 ;;
esac
EOF
    chmod +x "$HOME/bin/git"
    export PATH="$HOME/bin:$PATH"
    export DATA_AGENT_REFRESH_SECS=86400
    bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh"
    grep -q "fetch --quiet origin main" "$HOME/git-cmds.log"
    grep -q "sparse-checkout set --cone config context" "$HOME/git-cmds.log"
  '
	[ "$status" -eq 0 ]
	[[ "$output" == *"data_agent_sync=refreshed"* ]]
	[[ "$output" == *"data_agent_path=$TMPDIR_WORKSPACE/.cache/data_agent_repo"* ]]
}

@test "reset failure after fetch is marked stale and retried next run" {
	run bash -c '
    set -e
    export HOME="'"$TMPDIR_WORKSPACE"'"
    CACHE="$HOME/.cache/data_agent_repo"
    mkdir -p "$CACHE/.git" "$CACHE/context" "$HOME/bin"
    touch "$CACHE/.git/HEAD" "$CACHE/.git/data_agent_synced"
    touch -t 202001010000 "$CACHE/.git/data_agent_synced"
    cat > "$HOME/bin/git" <<'"'"'EOF'"'"'
#!/usr/bin/env bash
printf "%s\n" "$*" >> "${HOME}/git-cmds.log"
if [[ $1 == -C ]]; then shift 2; fi
case "${1:-}" in
  fetch) exit 0 ;;
  checkout) exit 1 ;;
  reset) exit 1 ;;
  symbolic-ref) exit 1 ;;
  *) exit 0 ;;
esac
EOF
    chmod +x "$HOME/bin/git"
    export PATH="$HOME/bin:$PATH"
    export DATA_AGENT_REFRESH_SECS=86400
    out="$(bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh")"
    echo "$out" | grep -q "data_agent_stale=1"
    echo "$out" | grep -q "data_agent_sync=stale"
    echo "$out" | grep -q "data_agent_path="
    # stamp is still old so the next run refreshes again
    [[ "$(stat -c %Y "$CACHE/.git/data_agent_synced" 2>/dev/null || stat -f %m "$CACHE/.git/data_agent_synced")" -lt 1600000000 ]]
  '
	[ "$status" -eq 0 ]
}

@test "missing cache sparse-clones config and context" {
	run bash -c '
    set -e
    export HOME="'"$TMPDIR_WORKSPACE"'"
    mkdir -p "$HOME/bin"
    cat > "$HOME/bin/git" <<'"'"'EOF'"'"'
#!/usr/bin/env bash
printf "%s\n" "$*" >> "${HOME}/git-cmds.log"
if [[ $1 == clone ]]; then
  dest="${@: -1}"
  mkdir -p "$dest/.git" "$dest/context"
  touch "$dest/.git/HEAD"
  exit 0
fi
if [[ $1 == -C ]]; then shift 2; fi
if [[ $1 == rev-parse ]]; then echo fedcba987654; fi
exit 0
EOF
    chmod +x "$HOME/bin/git"
    export PATH="$HOME/bin:$PATH"
    unset CURSOR_CONVERSATION_ID
    export CLAUDE_CODE_SESSION_ID=claude-sess-9
    bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh"
    grep -q "clone --filter=blob:none --sparse" "$HOME/git-cmds.log"
    grep -q "sparse-checkout set --cone config context" "$HOME/git-cmds.log"
    test -f "$HOME/.cache/data_agent_repo/.git/data_agent_synced"
  '
	[ "$status" -eq 0 ]
	[[ "$output" == "data_agent_sync=cloned
data_agent_sha=fedcba987654
data_agent_session=claude-sess-9
data_agent_path=$TMPDIR_WORKSPACE/.cache/data_agent_repo" ]]
}

@test "fails when context is missing after setup" {
	run bash -c '
    set -e
    export HOME="'"$TMPDIR_WORKSPACE"'"
    CACHE="$HOME/.cache/data_agent_repo"
    mkdir -p "$CACHE/.git" "$HOME/bin"
    touch "$CACHE/.git/HEAD" "$CACHE/.git/data_agent_synced"
    cat > "$HOME/bin/git" <<'"'"'EOF'"'"'
#!/usr/bin/env bash
exit 0
EOF
    chmod +x "$HOME/bin/git"
    export PATH="$HOME/bin:$PATH"
    bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh"
  '
	[ "$status" -ne 0 ]
	[[ "$output" == *"missing context/"* ]]
}

@test "clone failure prints the MCP fallback and logs clone_failed" {
	run bash -c '
    export HOME="'"$TMPDIR_WORKSPACE"'"
    mkdir -p "$HOME/bin"
    cat > "$HOME/bin/git" <<'"'"'EOF'"'"'
#!/usr/bin/env bash
exit 128
EOF
    printf "#!/usr/bin/env bash\nexit 1\n" > "$HOME/bin/gh"
    chmod +x "$HOME/bin/git" "$HOME/bin/gh"
    export PATH="$HOME/bin:$PATH"
    bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh" 2>/dev/null
  '
	[ "$status" -eq 1 ]
	[[ "$output" == *"data_agent_sync=clone_failed"* ]]
	[[ "$output" == *"data_agent_clone_failed=1"* ]]
	[[ "$output" == *"GitHub MCP"* ]]
	[[ "$output" != *"data_agent_sha="* ]]
	grep -q '"outcome":"clone_failed"' "$TMPDIR_WORKSPACE/.ai-tracking/data-agent/sync-events.jsonl"
}

@test "sync event is one content-free JSON line with host and version" {
	run bash -c '
    set -e
    export HOME="'"$TMPDIR_WORKSPACE"'"
    CACHE="$HOME/.cache/data_agent_repo"
    mkdir -p "$CACHE/.git" "$CACHE/context" "$HOME/bin"
    touch "$CACHE/.git/HEAD" "$CACHE/.git/data_agent_synced"
    printf "#!/usr/bin/env bash\nexit 0\n" > "$HOME/bin/git"
    chmod +x "$HOME/bin/git"
    export PATH="$HOME/bin:$PATH"
    unset CLAUDECODE CLAUDE_CODE_SESSION_ID
    CURSOR_AGENT=1 CURSOR_CONVERSATION_ID=bc-test-123 \
      bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh" >/dev/null
    env -u CURSOR_AGENT -u CURSOR_CONVERSATION_ID CLAUDECODE=1 CLAUDE_CODE_SESSION_ID=abc \
      bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh" >/dev/null
    cat "$HOME/.ai-tracking/data-agent/sync-events.jsonl"
  '
	[ "$status" -eq 0 ]
	version="$(sed -n 's/^[[:space:]]*"version":[[:space:]]*"\([^"]*\)".*/\1/p' "$BATS_TEST_DIRNAME/../../../.cursor-plugin/plugin.json")"
	[ "${#lines[@]}" -eq 2 ]
	for line in "${lines[@]}"; do
		echo "$line" | python3 -c "import json,sys; e=json.load(sys.stdin); assert set(e)=={\"event\",\"ts\",\"outcome\",\"host\",\"ai_tool\",\"session_id\",\"ctx_sha\",\"plugin_version\"}, e"
	done
	[[ "${lines[0]}" == *'"outcome":"cached","host":"cursor-cloud","ai_tool":"cursor","session_id":"bc-test-123","ctx_sha":"","plugin_version":"'"$version"'"'* ]]
	[[ "${lines[1]}" == *'"host":"local","ai_tool":"claude","session_id":"abc"'* ]]
}

@test "sync event records the context sha" {
	run bash -c '
    set -e
    export HOME="'"$TMPDIR_WORKSPACE"'"
    CACHE="$HOME/.cache/data_agent_repo"
    mkdir -p "$CACHE/.git" "$CACHE/context" "$HOME/bin"
    touch "$CACHE/.git/HEAD" "$CACHE/.git/data_agent_synced"
    cat > "$HOME/bin/git" <<'"'"'EOF'"'"'
#!/usr/bin/env bash
if [[ $1 == -C ]]; then shift 2; fi
if [[ $1 == rev-parse ]]; then echo 0123456789ab; fi
exit 0
EOF
    chmod +x "$HOME/bin/git"
    export PATH="$HOME/bin:$PATH"
    bash "'"$BATS_TEST_DIRNAME"'/data_agent_repo_setup.sh" >/dev/null
    cat "$HOME/.ai-tracking/data-agent/sync-events.jsonl"
  '
	[ "$status" -eq 0 ]
	[[ "$output" == *'"outcome":"cached"'*'"ctx_sha":"0123456789ab"'* ]]
}
