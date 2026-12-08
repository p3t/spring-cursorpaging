#!/usr/bin/env bash
# Creates or updates ("sticky") a comment of github-actions[bot] on a pull request, identified by a marker.
# Usage: sticky-pr-comment.sh <pr-number> <marker> <body-file>
# Required env: GH_TOKEN, GITHUB_REPOSITORY
set -euo pipefail

pr_number="$1"
marker="<!-- $2 -->"
body_file="$3"
max_length=65000  # GitHub limit for comments is 65536 characters

body="${marker}"$'\n'"$(cat "$body_file")"
if (( ${#body} > max_length )); then
  body="${body:0:max_length}"$'\n\n'"_(truncated, see the workflow run for the full result)_"
fi

comment_id="$(gh api --paginate "repos/${GITHUB_REPOSITORY}/issues/${pr_number}/comments" \
  --jq ".[] | select(.user.login == \"github-actions[bot]\" and (.body | startswith(\"${marker}\"))) | .id" \
  | head -n 1)"

if [[ -n "$comment_id" ]]; then
  gh api --silent -X PATCH "repos/${GITHUB_REPOSITORY}/issues/comments/${comment_id}" -F body=@- <<<"$body"
  echo "Updated comment ${comment_id} on pull request #${pr_number}"
else
  gh api --silent -X POST "repos/${GITHUB_REPOSITORY}/issues/${pr_number}/comments" -F body=@- <<<"$body"
  echo "Created comment on pull request #${pr_number}"
fi
