#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
trace=${1:?Usage: trace_report.sh trace.pftrace output-directory}
output=${2:?Provide a report directory}
mkdir -p "$output"

for query in "$toolkit"/perfetto/*.sql; do
  name=$(basename "$query" .sql)
  "${TRACE_PROCESSOR:-trace_processor_shell}" query --format csv --no-progress \
    --query-file "$query" "$trace" > "$output/$name.csv"
done
