#!/usr/bin/env bash
# Find all agent YAML files using v1 format (list-based operations)
# V1 format: operations is a YAML list (items start with "- ")
# V2 format: operations is a YAML dict (items are keyed by operation ID)

set -euo pipefail

# Accept optional directory argument, default to git repo root
REPO_ROOT="${1:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"

echo "=== V1 Agent Profile Discovery ===" >&2
echo "Scanning: ${REPO_ROOT}" >&2
echo "" >&2

v1_files=()
v2_files=()

# Function to detect if operations is a list (v1) or dict (v2)
# by parsing YAML directly without dependencies
detect_format() {
	local file="$1"
	local in_operations=false

	while IFS= read -r line; do
		# Skip empty lines and comments
		[[ -z ${line} || ${line} =~ ^[[:space:]]*# ]] && continue

		# Check if we found the operations key
		if [[ ${line} =~ ^operations:[[:space:]]*$ ]]; then
			in_operations=true
			continue
		fi

		# If we're in operations section, check the first non-empty line
		if ${in_operations}; then
			# Check if this line is a list item (starts with "- " after indentation)
			if [[ ${line} =~ ^[[:space:]]*-[[:space:]] ]]; then
				echo "v1"
				return
			# Check if this line is a dict key (has ":" after non-whitespace chars)
			elif [[ ${line} =~ ^[[:space:]]+[a-zA-Z_][a-zA-Z0-9_]*:[[:space:]]* ]]; then
				echo "v2"
				return
			fi
		fi
	done <"${file}"

	echo "unknown"
}

# Find all YAML files containing "operations:"
yaml_files=$(grep -rl "^operations:" "${REPO_ROOT}" --include="*.yaml" --include="*.yml" 2>/dev/null || true)
if [[ -n ${yaml_files} ]]; then
	sorted_files=$(echo "${yaml_files}" | sort)
	while IFS= read -r file; do
		[[ -z ${file} ]] && continue
		format=$(detect_format "${file}")

		rel_path="${file#"${REPO_ROOT}"/}"
		if [[ ${format} == "v1" ]]; then
			v1_files+=("${rel_path}")
		elif [[ ${format} == "v2" ]]; then
			v2_files+=("${rel_path}")
		fi
	done <<<"${sorted_files}"
fi

echo "V1 Agents (need conversion): ${#v1_files[@]}" >&2
for f in "${v1_files[@]}"; do echo "  - ${f}" >&2; done

echo "" >&2
echo "V2 Agents (already converted): ${#v2_files[@]}" >&2

echo "" >&2
echo "Total: $((${#v1_files[@]} + ${#v2_files[@]})) agent profiles found" >&2

# Output JSON array of v1 files to stdout for easy parsing
# Handle empty array case to return [] instead of [""]
if [[ ${#v1_files[@]} -eq 0 ]]; then
	echo "[]"
else
	printf '%s\n' "${v1_files[@]}" | jq -R . | jq -s .
fi
