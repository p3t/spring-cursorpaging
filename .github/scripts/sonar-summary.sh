#!/usr/bin/env bash
# Writes a Markdown table of the open SonarCloud issues of a branch to the GitHub job summary.
# Required env: SONAR_PROJECT_KEY, SONAR_BRANCH_NAME
# Optional env: SONAR_TOKEN, SONAR_HOST_URL, SONAR_REPORT_TASK, GITHUB_STEP_SUMMARY, MAX_ISSUES
set -euo pipefail

SONAR_HOST_URL="${SONAR_HOST_URL:-https://sonarcloud.io}"
SONAR_REPORT_TASK="${SONAR_REPORT_TASK:-target/sonar/report-task.txt}"
GITHUB_STEP_SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
MAX_ISSUES="${MAX_ISSUES:-100}"

curl_args=(--silent --show-error --fail --get)
if [[ -n "${SONAR_TOKEN:-}" ]]; then
  curl_args+=(--header "Authorization: Bearer ${SONAR_TOKEN}")
fi

# The scanner only uploads the report; wait until SonarCloud has processed it.
if [[ -f "$SONAR_REPORT_TASK" ]]; then
  ce_task_url="$(grep '^ceTaskUrl=' "$SONAR_REPORT_TASK" | cut -d= -f2-)"
  status="PENDING"
  for _ in $(seq 1 60); do
    status="$(curl "${curl_args[@]}" "$ce_task_url" | jq -r '.task.status')"
    [[ "$status" == "PENDING" || "$status" == "IN_PROGRESS" ]] || break
    sleep 5
  done
  if [[ "$status" != "SUCCESS" ]]; then
    echo "::warning::Sonar analysis task did not succeed (status: $status), issue list may be outdated."
  fi
fi

issues_json="$(curl "${curl_args[@]}" "${SONAR_HOST_URL}/api/issues/search" \
  --data-urlencode "componentKeys=${SONAR_PROJECT_KEY}" \
  --data-urlencode "branch=${SONAR_BRANCH_NAME}" \
  --data-urlencode "resolved=false" \
  --data-urlencode "s=SEVERITY" \
  --data-urlencode "asc=false" \
  --data-urlencode "ps=${MAX_ISSUES}")"

total="$(jq -r '.total' <<<"$issues_json")"
branch_enc="$(jq -rn --arg v "$SONAR_BRANCH_NAME" '$v|@uri')"
issues_url="${SONAR_HOST_URL}/project/issues?id=${SONAR_PROJECT_KEY}&branch=${branch_enc}&resolved=false"

{
  echo "## Sonar issues"
  echo
  if [[ "$total" == "0" ]]; then
    echo "No open issues found on branch \`${SONAR_BRANCH_NAME}\`. :tada:"
  else
    echo "[${total} open issue(s)](${issues_url}) on branch \`${SONAR_BRANCH_NAME}\`."
    if (( total > MAX_ISSUES )); then
      echo "Showing the first ${MAX_ISSUES}."
    fi
    echo
    echo "| Severity | Type | Rule | File | Message |"
    echo "|----------|------|------|------|---------|"
    jq -r --arg host "$SONAR_HOST_URL" --arg project "$SONAR_PROJECT_KEY" --arg branch "$branch_enc" '
      def esc: gsub("\\|"; "\\|") | gsub("\n"; " ");
      .issues[] |
      (.component | sub("^[^:]*:"; "")) as $file |
      "| \(.severity) | \(.type) | \(.rule) | \($file | esc)\(if .line then ":\(.line)" else "" end) | [\(.message | esc)](\($host)/project/issues?id=\($project)&branch=\($branch)&open=\(.key)) |"
    ' <<<"$issues_json"
  fi
} >>"$GITHUB_STEP_SUMMARY"
