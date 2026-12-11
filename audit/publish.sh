#!/usr/bin/env bash
# Publish the 1.21.11 fixes to main and cut releases in the four repositories this
# sandbox cannot write to (its credential is a repo-scoped proxy token, so only
# SpiderSense-1.21.9 could be pushed from inside the session).
#
# Run it on a machine that is logged in as Nort8985 with push rights on all repos:
#
#   gh auth status                 # must show a token that can write to the repos below
#   bash audit/publish.sh --check  # dry run: verify each patch applies to current main
#   bash audit/publish.sh          # apply, push main, tag, trigger/await the release
#   bash audit/publish.sh --no-release Baritone   # one repo, main only
#
# What it never does: force-push, rewrite history, delete anything. If a patch does not
# apply to the current tip of main, that repo is skipped and reported.
set -uo pipefail

OWNER="${OWNER:-Nort8985}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PATCHDIR="$HERE/patches"
WORK="${WORKDIR:-$(mktemp -d /tmp/publish.XXXXXX)}"
DRY=0; DO_RELEASE=1; WATCH=1; ONLY=()
for a in "$@"; do
  case "$a" in
    --check) DRY=1 ;;
    --no-release) DO_RELEASE=0 ;;
    --no-watch) WATCH=0 ;;
    --*) echo "unknown option $a" >&2; exit 2 ;;
    *) ONLY+=("$a") ;;
  esac
done

# repo : patch file              : version to tag        : how the release is cut
#   am    = git am onto main and push
#   tag   = push an annotated tag (the repo's release workflow triggers on v*)
#   dispatch = gh workflow run with inputs (the repo releases from a manual run)
set_repo_table() {
  REPOS=(Baritone BuildVision ChestFound SpiderSense-1.21.9-PRO)
  PATCH=(Baritone-1.21.11-fixes.patch BuildVision-1.21.11-fixes.patch \
         ChestFound-1.21.11-fixes.patch SpiderSense-1.21.9-PRO-1.21.11-fixes.patch)
  TAGS=(v1.0.4 v1.0.5 v1.0.4 v1.1.1+1.21.11)
  RELEASE_MODE=(tag tag dispatch dispatch)
  RELEASE_JOB=("release.yml" "release.yml" \
               "build.yml:release_tag=${TAGS[2]}" \
               "release.yml:")
  TITLE=("Baritone 1.0.4" "BuildVision 1.0.5" "ChestFound 1.0.4" "SpiderSense PRO 1.1.1")
}
set_repo_table

say()  { printf '\n\033[1m== %s\033[0m\n' "$*"; }
ok()   { printf '   \033[32mok\033[0m %s\n' "$*"; }
bad()  { printf '   \033[31mFAIL\033[0m %s\n' "$*"; }

selected() {
  [ ${#ONLY[@]} -eq 0 ] && return 0
  local r; for r in "${ONLY[@]}"; do [ "$r" = "$1" ] && return 0; done
  return 1
}


# Poll the newest workflow run of the repo until it finishes, so the script reports the
# build/release outcome instead of only "triggered". The raw log host is not always
# reachable, so only the status is read.
watch_repo() {
  local repo="$1" wf="${2:-}" i state concl
  [ "$WATCH" = 1 ] || return 0
  echo "   waiting for CI (up to 12 min)..."
  for i in $(seq 1 72); do
    sleep 10
    local row
    row=$(gh run list -R "$OWNER/$repo" --limit 1 --json status,conclusion --jq '.[0] | [.status, (.conclusion // "-")] | @tsv' 2>/dev/null)
    state="${row%%\t*}"; concl="${row#*\t}"
    [ -n "${state:-}" ] || continue
    case "$state" in
      completed)
        if [ "$concl" = "success" ]; then ok "CI $concl"; else bad "CI $concl - open the run page"; fi
        return 0 ;;
    esac
    [ $((i % 6)) -eq 0 ] && echo "   still $state..."
  done
  echo "   still running; check https://github.com/$OWNER/$repo/actions"
}

FAILED=(); DONE=()
for i in "${!REPOS[@]}"; do
  repo="${REPOS[$i]}"; patch="${PATCH[$i]}"; tag="${TAGS[$i]}"; mode="${RELEASE_MODE[$i]}"
  selected "$repo" || continue
  say "$repo ($tag)"

  if [ ! -f "$PATCHDIR/$patch" ]; then bad "missing $patch"; FAILED+=("$repo: patch"); continue; fi

  dir="$WORK/$repo"
  if ! git clone -q --depth=50 "https://github.com/$OWNER/$repo.git" "$dir"; then
    bad "clone failed (no read access?)"; FAILED+=("$repo: clone"); continue
  fi
  git -C "$dir" config user.name  "${GIT_NAME:-Nort8985}"
  git -C "$dir" config user.email "${GIT_EMAIL:-assasin22052007@gmail.com}"
  if ! git -C "$dir" checkout -q main 2>/dev/null; then
    bad "no main branch"; FAILED+=("$repo: main"); continue
  fi
  before="$(git -C "$dir" rev-parse HEAD)"
  ok "main is at ${before:0:7}"

  if ! git -C "$dir" apply --check "$PATCHDIR/$patch"; then
    bad "patch does not apply to ${before:0:7} - main has moved; resolve by hand"
    FAILED+=("$repo: patch"); continue
  fi
  ok "patch applies cleanly"
  if ! git -C "$dir" am -q "$PATCHDIR/$patch"; then
    bad "git am failed"; git -C "$dir" am --abort 2>/dev/null; FAILED+=("$repo: am"); continue
  fi
  after="$(git -C "$dir" rev-parse HEAD)"
  ok "commit $(printf %.7s "$after") by $(git -C "$dir" log -1 --format='%an <%ae>')"

  if [ "$DRY" = 1 ]; then
    echo "   (dry run: nothing pushed)"
    DONE+=("$repo: checked")
    continue
  fi

  if ! git -C "$dir" push -q origin "main:main"; then
    bad "push to main rejected"; FAILED+=("$repo: push"); continue
  fi
  ok "pushed main ${before:0:7}..${after:0:7}"

  [ "$DO_RELEASE" = 0 ] && { DONE+=("$repo: main only"); continue; }

  case "$mode" in
    tag)
      if git -C "$dir" rev-parse -q --verify "refs/tags/${tag}^{commit}" >/dev/null; then
        bad "tag $tag already exists; push it yourself after retargeting"
      else
        git -C "$dir" tag -a "$tag" -m "${TITLE[$i]}"
        if git -C "$dir" push -q origin "refs/tags/$tag"; then
          ok "tagged $tag -> the release workflow builds and publishes it"
        else
          bad "could not push the tag"
        fi
      fi
      watch_repo "$repo" ;;
    dispatch)
      wf="${RELEASE_JOB[$i]%%:*}"
      input="${RELEASE_JOB[$i]#*:}"
      if [ -n "$input" ]; then
        gh workflow run "$wf" -R "$OWNER/$repo" -f "${input%%=*}=${input#*=}" --ref main
      else
        gh workflow run "$wf" -R "$OWNER/$repo" --ref main
      fi
      ok "dispatched $wf on main"
      watch_repo "$repo" ;;
  esac
  DONE+=("$repo: published")
  echo "   release page: https://github.com/$OWNER/$repo/releases"
done

if [ "$DRY" = 0 ]; then
  say "Cleanup"
  echo "clones left in $WORK (delete when you are done)"
fi
say "Summary"
for d in ${DONE[@]+"${DONE[@]}"}; do ok "$d"; done
for f in ${FAILED[@]+"${FAILED[@]}"}; do bad "$f"; done
[ ${#FAILED[@]} -eq 0 ] || exit 1
