#!/usr/bin/env bash
# merge-sarif.sh <output> <files...>
# Puts the results of all modules into one run. GitHub accepts only one run for each category.
set -euo pipefail

output=$1
shift

jq --slurp '
  .[0] * {
    runs: [
      .[0].runs[0] * {
        originalUriBaseIds: (map(.runs[0].originalUriBaseIds // {}) | add),
        tool: {driver: {rules: (map(.runs[0].tool.driver.rules // []) | add | unique_by(.id))}},
        results: (map(.runs[0].results) | add | map(del(.ruleIndex)))
      }
    ]
  }
' "$@" > "$output"

jq --raw-output '"\(input_filename): \(.runs[0].results | length) results"' "$output"
