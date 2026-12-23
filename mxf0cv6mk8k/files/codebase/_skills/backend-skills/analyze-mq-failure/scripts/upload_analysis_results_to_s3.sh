#!/usr/bin/env bash
set -euo pipefail

# Exit codes:
#   0 - success, every expected JSON file uploaded and verified in S3
#   1 - genuine failure: AWS upload or head-object verification failed (REPORT this in Slack)
#   2 - usage / argument error
#   3 - not ready yet: local results dir missing or fewer JSON files than expected (RETRY)
#
# All diagnostic and failure messages are written to stderr so they surface as errors
# in the agent / CI log regardless of how stdout is captured. Only the final success
# line is written to stdout.

err() { echo "$@" >&2; }

if [ "$#" -ne 2 ]; then
  err "Usage: $0 <test_run_id> <expected_json_count>"
  exit 2
fi

test_run_id="$1"
expected="$2"

if ! [[ $expected =~ ^[0-9]+$ ]]; then
  err "Expected JSON count must be an integer, got: $expected"
  exit 2
fi

local_dir=".tmp/mq_failure_analysis/$test_run_id"
bucket="faire-us-east-1-tools2-trunk-merge-queue-failure-data"
s3_prefix="culprit-finder-result/$test_run_id"

if [ ! -d "$local_dir" ]; then
  err "NOT_READY: results directory '$local_dir' does not exist yet. Expected $expected JSON file(s)."
  err "Write one '<pr_number>.json' file per PR into '$local_dir' before uploading, then retry."
  exit 3
fi

actual=$(find "$local_dir" -type f -name '*.json' | wc -l | tr -d ' ')
if [ "$actual" -ne "$expected" ]; then
  err "NOT_READY: expected $expected JSON file(s) in '$local_dir' but found $actual. Retry after writing the remaining file(s)."
  exit 3
fi

upload_stderr=$(mktemp)
trap 'rm -f "$upload_stderr"' EXIT

if ! aws s3 cp "$local_dir/" "s3://$bucket/$s3_prefix/" \
  --recursive \
  --exclude "*" \
  --include "*.json" \
  --content-type "application/json" \
  --only-show-errors \
  2>"$upload_stderr"; then
  err "S3_UPLOAD_FAILED: aws s3 cp to s3://$bucket/$s3_prefix/ failed:"
  sed 's/^/  /' "$upload_stderr" >&2
  exit 1
fi

while IFS= read -r -d '' json_file; do
  relative_path="${json_file#"$local_dir"/}"
  if ! aws s3api head-object \
    --bucket "$bucket" \
    --key "$s3_prefix/$relative_path" \
    >/dev/null \
    2>"$upload_stderr"; then
    err "S3_VERIFY_FAILED: object missing after upload: s3://$bucket/$s3_prefix/$relative_path"
    sed 's/^/  /' "$upload_stderr" >&2
    exit 1
  fi
done < <(find "$local_dir" -type f -name '*.json' -print0)

echo "S3_UPLOAD_OK: $actual JSON file(s) uploaded and verified at s3://$bucket/$s3_prefix/"
