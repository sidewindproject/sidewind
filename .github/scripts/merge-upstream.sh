#!/usr/bin/env bash
# Merges an upstream NewPipe ref into the current branch, applying the rules in
# .github/upstream-merge.txt. Leaves a merge commit on success.
#
#   merge-upstream.sh <ref> <message> <report-file>
#
# Writes a Markdown note for the pull request to <report-file>: fork-owned files
# NewPipe changed, and upstream workflows that are new or changed.
# Exits 0 when merged, 1 on conflicts it can't resolve (the conflicting files
# are printed and the merge is aborted, or left in progress to be finished by
# hand with KEEP_CONFLICTS=1), 2 on bad usage.
set -euo pipefail

REF="${1:?usage: merge-upstream.sh <ref> <message> <report-file>}"
MESSAGE="${2:?missing merge message}"
REPORT="${3:?missing report file}"
RULES="$(git rev-parse --show-toplevel)/.github/upstream-merge.txt"

keep=()
removed=()
while read -r kind path; do
  case "$kind" in
    keep) keep+=("$path") ;;
    removed) removed+=("$path") ;;
    *) echo "Unknown rule '$kind' in $RULES" >&2; exit 2 ;;
  esac
done < <(grep -vE '^[[:space:]]*(#|$)' "$RULES")

# "keep" files: a merge driver that keeps our side, set up only for this
# repository's .git, so no tracked file has to change. Any info/attributes of
# your own is put back afterwards.
GIT_DIR="$(git rev-parse --git-common-dir)"
ATTRS="$GIT_DIR/info/attributes"
mkdir -p "$GIT_DIR/info"
if [ -e "$ATTRS" ]; then
  cp "$ATTRS" "$ATTRS.sidewind-backup"
  trap 'mv "$ATTRS.sidewind-backup" "$ATTRS"' EXIT
else
  trap 'rm -f "$ATTRS"' EXIT
fi
for p in "${keep[@]}"; do
  echo "$p merge=sidewind-ours"
done >> "$ATTRS"
git config merge.sidewind-ours.name "keep Sidewind's version"
git config merge.sidewind-ours.driver true

BASE="$(git merge-base HEAD "$REF")"
exclude=()
for p in "${keep[@]}" "${removed[@]}"; do
  exclude+=(":(exclude)$p")
done
owned_changes="$(git diff --name-only "$BASE" "$REF" -- "${keep[@]}" "${removed[@]}")"
workflow_changes="$(git diff --name-only "$BASE" "$REF" -- .github/workflows "${exclude[@]}")"

if ! git merge --no-ff --no-edit -m "$MESSAGE" "$REF" >/dev/null; then
  # Files deleted here that NewPipe changed: keep them deleted.
  mapfile -t gone < <(git ls-files --unmerged -- "${removed[@]}" | cut -f2 | sort -u)
  if [ "${#gone[@]}" -gt 0 ]; then
    git rm -q -- "${gone[@]}"
  fi
  conflicts="$(git diff --name-only --diff-filter=U)"
  if [ -n "$conflicts" ]; then
    if [ "${KEEP_CONFLICTS:-0}" != 1 ]; then
      git merge --abort
    fi
    echo "$conflicts"
    exit 1
  fi
  git commit -q --no-edit
fi

# Files NewPipe added that match a "removed" rule (e.g. a new README
# translation): drop them too, in the same merge commit.
mapfile -t added < <(git ls-files -- "${removed[@]}")
if [ "${#added[@]}" -gt 0 ]; then
  git rm -q -- "${added[@]}"
  git commit -q --amend --no-edit
fi

{
  if [ -n "$owned_changes" ]; then
    echo "NewPipe changed these files that Sidewind keeps its own version of, or"
    echo "removed. Sidewind's version was kept; check whether anything should be"
    echo "carried over by hand:"
    echo
    echo "$owned_changes" | sed 's/^/- `/; s/$/`/'
    echo
  fi
  if [ -n "$workflow_changes" ]; then
    echo "**Upstream workflows are new or changed.** They run in this repository"
    echo "once merged, so review them, or remove them and add them to"
    echo "\`.github/upstream-merge.txt\`:"
    echo
    echo "$workflow_changes" | sed 's/^/- `/; s/$/`/'
    echo
  fi
} > "$REPORT"
