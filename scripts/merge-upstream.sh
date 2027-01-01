#!/usr/bin/env bash
# Merges a HeliBoard version into a new local branch and reports what needs a person. Never pushes or releases.
#
#   scripts/merge-upstream.sh v4.3          merge on the new branch heliboard-v4.3, stop at conflicts
#   scripts/merge-upstream.sh --try v4.3    only report, and put everything back
#
# The steps after it are in docs/UPSTREAM.md.
set -euo pipefail

HELIBOARD=https://github.com/HeliBorg/HeliBoard
# HeliBoard files that Oscar repeats parts of, so a change there may be needed in Oscar's file too
REPEATED=(
    app/src/main/AndroidManifest.xml          # the two services: app/src/oscar/AndroidManifest.xml
    app/build.gradle.kts                      # build types: app/oscar.gradle
    app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java # finishInput: OscarText.kt
)

try=
if [ "${1:-}" = --try ]; then try=1; shift; fi
tag=${1:?which HeliBoard version? for example v4.3}
cd "$(git rev-parse --show-toplevel)"
if [ -n "$(git status --porcelain)" ]; then echo "Commit or remove your changes first."; exit 2; fi

git fetch --quiet --no-tags "$HELIBOARD" "refs/tags/$tag:refs/tags/$tag"
start=$(git symbolic-ref --quiet --short HEAD || git rev-parse HEAD)
old=$(git merge-base HEAD "$tag")
branch=heliboard-$tag

undo() {
    git merge --abort 2> /dev/null || true
    git switch --quiet "$start"
    git branch --quiet -D "$branch"
}
if [ -n "$try" ]; then trap undo EXIT; trap 'exit 1' INT TERM PIPE; fi

git switch --quiet --create "$branch"
hooks=$(git grep -Ic OSCAR -- . ':!app/src/oscar' ':!app/src/testOscar' ':!docs' ':!scripts' | sort)

merged=0
git merge --no-ff --no-edit --quiet -m "Merge HeliBoard $tag" "$tag" > /dev/null 2>&1 || merged=$?
mapfile -t conflicts < <(git diff --name-only --diff-filter=U)
if [ "$merged" != 0 ] && [ "${#conflicts[@]}" = 0 ]; then
    echo "The merge did not start."
    if [ -z "$try" ]; then undo; fi
    exit 2
fi

echo "HeliBoard: $(git describe --tags "$old") -> $tag, $(git diff --name-only "$old" "$tag" | wc -l) files"
echo "Conflicts: ${#conflicts[@]}"
for file in "${conflicts[@]}"; do echo "  $file"; done

echo "Oscar's changes in HeliBoard's files (lines marked OSCAR):"
if [ "$(git grep -Ic OSCAR -- . ':!app/src/oscar' ':!app/src/testOscar' ':!docs' ':!scripts' | sort)" = "$hooks" ]; then
    echo "  all there"
else
    echo "  DIFFERENT, compare with the list in docs/UPSTREAM.md"
fi
echo "Changed files that Oscar repeats parts of:"
changed=$(git diff --stat "$old" "$tag" -- "${REPEATED[@]}" | sed '$d')
echo "${changed:-  none}"

if [ -n "$try" ]; then
    echo "Only a try: nothing is kept."
elif [ "$merged" = 0 ]; then
    python3 scripts/oscar_names.py 2> /dev/null || python scripts/oscar_names.py
    if [ -n "$(git status --porcelain)" ]; then
        git add app/src/oscar/res
        git commit --quiet -m "Update Oscar's name in the new translations"
    fi
    echo "Merged on the local branch $branch. Nothing was pushed. Next: the tests, see docs/UPSTREAM.md."
else
    echo "Solve the conflicts on the local branch $branch, then: git commit, scripts/oscar_names.py, and the tests."
fi
[ "$merged" = 0 ]
