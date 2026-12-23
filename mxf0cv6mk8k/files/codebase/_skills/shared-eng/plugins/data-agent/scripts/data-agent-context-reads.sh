#!/bin/sh
# Cursor team hook (postToolUse) and Claude Code plugin hook (PostToolUse): log Data Agent
# context-file touches to Faire's OTel collector. One script reads both payload shapes.
# Needs sh, jq, and curl only (no python3 or faire). Never blocks: no output, exit 0, 2s cap.
# Reference copy of the Cursor dashboard hook; bundled for Claude in plugins/data-agent/.

[ "${DATA_AGENT_CONTEXT_READS_DISABLED-}" = "1" ] && exit 0
input=$(cat)

# Cheap pre-filter: most tool calls never mention a context directory, so skip jq for them.
case "${input}" in
*'"Read"'* | *'"Grep"'* | *'"Glob"'* | *'"Shell"'* | *'"Bash"'*) ;;
*) exit 0 ;;
esac
case "${input}" in
*context/* | *semantic_layer/*) ;;
*) exit 0 ;;
esac

command -v jq >/dev/null 2>&1 || exit 0
command -v curl >/dev/null 2>&1 || exit 0

# Staging OTel endpoint default for now; switch to prod once Troy Tao confirms the prod endpoint.
endpoint="${FAIRE_OTEL_ENDPOINT:-https://otel-http.api.staging.faire.dev/v1/logs}"
surface="${DATA_AGENT_SURFACE:-other}"
if [ -n "${CURSOR_CLOUD_AGENT_USER_EMAIL_ADDRESS-}" ] || [ -n "${CURSOR_CLOUD-}" ]; then
	is_cloud="1"
else
	is_cloud="0"
fi

payload=$(
	printf '%s' "${input}" | jq -c \
		--arg claude_session "${CLAUDE_CODE_SESSION_ID-}" \
		--arg user "${USER-}" \
		--arg surface "${surface}" \
		--arg is_cloud "${is_cloud}" \
		'
def s($v): {stringValue: (if $v == null then "" else ($v | tostring) end)};

def decode_input:
  if type == "string" then
    (try fromjson catch .)
  else
    .
  end;

def input_strings($tool):
  decode_input
  | if type == "object" then
      (
        if $tool == "Read" then
          [.file_path, .path, .target_file]
        elif $tool == "Grep" then
          [.path, .target_directory, .glob]
        elif $tool == "Glob" then
          [.path, .target_directory, .glob_pattern, .pattern]
        elif $tool == "Shell" or $tool == "Bash" then
          [.command]
        else
          []
        end
      )[]
      | select(type == "string")
    elif type == "string" then
      .
    else
      empty
    end;

def in_checkout:
  tostring | test("data-agent|data_agent_repo");

# Anchor absolute paths directly on the checkout directory (no extra subdirs before context/ or
# semantic_layer/) with a non-greedy leading prefix so repeated context/ segments stay intact.
def path_re:
  "(?:(?<abs>(?:/[\\w.@+-]+)*?/[\\w.@+-]*(?:data-agent|data_agent_repo)[\\w.@+-]*)/|(?<![\\w./-])(?:\\./)?)(?<rel>(?:context|semantic_layer)(?:/[\\w.@+-]+)+)";

def context_paths($workspace_is_checkout):
  match(path_re; "g")
  | (.captures[] | select(.name == "abs") | .string) as $abs
  | (.captures[] | select(.name == "rel") | .string | sub("\\.+$"; "")) as $rel
  | if $abs == null then
      if $workspace_is_checkout then {path: $rel, checkout: "repo"} else empty end
    else
      {path: $rel, checkout: (if ($abs | contains("data_agent_repo")) then "plugin_cache" else "repo" end)}
    end;

def now_ns:
  now as $t
  | ($t | floor) as $sec
  | ((($t - $sec) * 1000000) | floor | if . < 0 then 0 elif . > 999999 then 999999 else . end) as $us
  | "\($sec)\(("000000" + ($us | tostring))[-6:])000";

if type != "object" then
  empty
else
  . as $event
  | ($event.hook_event_name) as $name
  | (($event.tool_name // "") | tostring) as $tool
  | if ($name != null and $name != "postToolUse" and $name != "PostToolUse") then
      empty
    elif ($tool != "Read" and $tool != "Grep" and $tool != "Glob" and $tool != "Shell" and $tool != "Bash") then
      empty
    else
      (
        ($name == "PostToolUse")
        or ($name == null and (($event.session_id // "") != "") and (($event.conversation_id // "") == ""))
      ) as $claude
      | (if $claude then
          if ($event.session_id // "") != "" then $event.session_id else $claude_session end
        else
          $event.conversation_id
        end) as $session
      | (if $claude then "claude_code" else "cursor" end) as $client
      | (if $claude then "claude_plugin" else "team" end) as $origin
      | (if $claude then "claude_code" elif $is_cloud == "1" then "cloud_agent" else "desktop" end) as $surface_kind
      | (if ($event.model_id // "") != "" then $event.model_id else $event.model end) as $model
      | (
          [($event.cwd // "")]
          + (if ($event.workspace_roots | type) == "array" then $event.workspace_roots else [] end)
          | any(.[]; in_checkout)
        ) as $workspace_is_checkout
      | (
          reduce ($event.tool_input | input_strings($tool) | context_paths($workspace_is_checkout)) as $item (
            {};
            if has($item.path) then . else .[$item.path] = $item.checkout end
          )
        ) as $found
      | if ($found | length) == 0 then
          empty
        else
          now_ns as $ts
          | {
              resourceLogs: [
                {
                  resource: {
                    attributes: [
                      {key: "service.name", value: s("cursor")},
                      {key: "service", value: s("cursor")},
                      {key: "origin", value: s("hooks")},
                      {key: "source", value: s("dataAgentContextRead")},
                      {key: "version", value: s("1.0.0")},
                      {key: "cursor.surface", value: s($surface_kind)},
                      {key: "cursor.hook.origin", value: s($origin)}
                    ]
                  },
                  scopeLogs: [
                    {
                      scope: {name: "cursor.telemetry", version: "0.1.0"},
                      logRecords: [
                        $found | to_entries[] | {
                          timeUnixNano: $ts,
                          severityNumber: 9,
                          severityText: "INFO",
                          body: s("data_agent.context_read"),
                          attributes: [
                            {key: "cursor.conversation.id", value: s($session)},
                            {key: "cursor.generation.id", value: s($event.generation_id)},
                            {key: "cursor.tool_call.id", value: s($event.tool_use_id)},
                            {key: "cursor.tool.name", value: s($tool)},
                            {key: "cursor.model", value: s($model)},
                            {key: "user.email", value: s($event.user_email)},
                            {key: "user.name", value: s($user)},
                            {key: "data_agent.client", value: s($client)},
                            {key: "data_agent.context.path", value: s(.key)},
                            {key: "data_agent.checkout", value: s(.value)},
                            {key: "data_agent.surface", value: s($surface)}
                          ]
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        end
    end
end
' 2>/dev/null
) || exit 0

[ -n "${payload}" ] || exit 0

printf '%s' "${payload}" | curl -sS --max-time 2 --connect-timeout 2 -X POST \
	-H 'Content-Type: application/json' \
	--data-binary @- \
	"${endpoint}" >/dev/null 2>&1 || true
exit 0
