#!/usr/bin/env bash
# Writes the SonarCloud quality gate status and a Markdown table of the open issues of a branch
# to the GitHub job summary. Exits with 1 if the quality gate failed.
# Required env: SONAR_PROJECT_KEY, SONAR_BRANCH_NAME
# Optional env: SONAR_TOKEN, SONAR_HOST_URL, SONAR_REPORT_TASK, GITHUB_STEP_SUMMARY, MAX_ISSUES,
#               SONAR_SUMMARY_FILE (write the summary to this file instead of GITHUB_STEP_SUMMARY),
#               SONAR_SCAN_OUTCOME (outcome of the scan step: success/failure)
set -uo pipefail

SONAR_HOST_URL="${SONAR_HOST_URL:-https://sonarcloud.io}"
SONAR_REPORT_TASK="${SONAR_REPORT_TASK:-target/sonar/report-task.txt}"
GITHUB_STEP_SUMMARY="${SONAR_SUMMARY_FILE:-${GITHUB_STEP_SUMMARY:-/dev/stdout}}"
MAX_ISSUES="${MAX_ISSUES:-100}"

summary() { echo "$@" >>"$GITHUB_STEP_SUMMARY"; }


if [[ -n "${SONAR_SCAN_OUTCOME:-}" && "$SONAR_SCAN_OUTCOME" != "success" ]]; then
  echo "::error title=Sonar scan failed::The Sonar scan step finished with '${SONAR_SCAN_OUTCOME}', see its log. The issues below are from the last successful analysis (if any)."
  summary "> [!CAUTION]"
  summary "> The Sonar scan failed (\`${SONAR_SCAN_OUTCOME}\`), see the log of the *Sonar scan* step."
  summary "> The issues below are from the last successful analysis of the branch (if any)."
  summary
fi

curl_args=(--silent --show-error --fail --get)
if [[ -n "${SONAR_TOKEN:-}" ]]; then
  curl_args+=(--header "Authorization: Bearer ${SONAR_TOKEN}")
fi

# The scanner only uploads the report; wait until SonarCloud has processed it.
if [[ -f "$SONAR_REPORT_TASK" ]]; then
  ce_task_url="$(grep '^ceTaskUrl=' "$SONAR_REPORT_TASK" | cut -d= -f2-)"
  # Never send the token anywhere but the Sonar host (the report file may come from an untrusted build).
  if [[ "$ce_task_url" != "${SONAR_HOST_URL}/"* ]]; then
    echo "::error::Unexpected ceTaskUrl '${ce_task_url}' in ${SONAR_REPORT_TASK}"
    exit 1
  fi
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

sonar_get() {
  # Fall back to anonymous access (public projects) in case the token is rejected.
  local out
  out="$(curl "${curl_args[@]}" "$@" 2>&1)" || out="$(curl --silent --show-error --fail --get "$@" 2>&1)" || {
    echo "$out"
    return 1
  }
  echo "$out"
}

branch_enc="$(jq -rn --arg v "$SONAR_BRANCH_NAME" '$v|@uri')"
dashboard_url="${SONAR_HOST_URL}/dashboard?id=${SONAR_PROJECT_KEY}&branch=${branch_enc}"
exit_code=0

summary "## Sonar quality gate"
summary
if gate_json="$(sonar_get "${SONAR_HOST_URL}/api/qualitygates/project_status" \
    --data-urlencode "projectKey=${SONAR_PROJECT_KEY}" \
    --data-urlencode "branch=${SONAR_BRANCH_NAME}")"; then
  gate_status="$(jq -r '.projectStatus.status' <<<"$gate_json")"
  case "$gate_status" in
    OK) summary ":white_check_mark: [Quality gate passed](${dashboard_url}) on branch \`${SONAR_BRANCH_NAME}\`." ;;
    ERROR)
      exit_code=1
      echo "::error title=Sonar quality gate failed::Quality gate failed on branch '${SONAR_BRANCH_NAME}', see the job summary or ${dashboard_url}"
      summary ":x: [Quality gate failed](${dashboard_url}) on branch \`${SONAR_BRANCH_NAME}\`."
      summary
      summary "| Metric | Actual | Threshold |"
      summary "|--------|--------|-----------|"
      jq -r '.projectStatus.conditions[] | select(.status == "ERROR")
        | "| \(.metricKey) | \(.actualValue) | \(.comparator) \(.errorThreshold) |"' <<<"$gate_json" >>"$GITHUB_STEP_SUMMARY"
      ;;
    *) summary ":grey_question: [Quality gate status](${dashboard_url}): \`${gate_status}\`." ;;
  esac
else
  echo "::warning title=Sonar quality gate::Could not fetch the quality gate status: ${gate_json}"
  summary "Could not fetch the quality gate status: \`${gate_json}\`"
fi
summary
summary "## Sonar issues"
summary

fetch_issues() {
  sonar_get "${SONAR_HOST_URL}/api/issues/search" \
    --data-urlencode "componentKeys=${SONAR_PROJECT_KEY}" \
    --data-urlencode "branch=${SONAR_BRANCH_NAME}" \
    --data-urlencode "resolved=false" \
    --data-urlencode "s=SEVERITY" \
    --data-urlencode "asc=false" \
    --data-urlencode "ps=${MAX_ISSUES}"
}

if ! issues_json="$(fetch_issues)"; then
  echo "::warning title=Sonar issues::Could not fetch issues for branch '${SONAR_BRANCH_NAME}': ${issues_json}"
  summary "Could not fetch the issues of branch \`${SONAR_BRANCH_NAME}\` from Sonar: \`${issues_json}\`"
  exit "$exit_code"
fi

total="$(jq -r '.total' <<<"$issues_json")"
issues_url="${SONAR_HOST_URL}/project/issues?id=${SONAR_PROJECT_KEY}&branch=${branch_enc}&resolved=false"

if [[ "$total" != "0" ]]; then
  echo "::notice title=Sonar issues::${total} open issue(s) on branch '${SONAR_BRANCH_NAME}', see the job summary."
fi

{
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

exit "$exit_code"
