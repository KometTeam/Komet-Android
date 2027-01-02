#!/usr/bin/env bash
set -euo pipefail

version=$1
code=$2
tag="v$version"
title="Komet $version"
notes="$RUNNER_TEMP/notes.txt"
prerelease=false
if [[ "$version" == *-* ]]; then
  prerelease=true
  title="$tag"
fi

python3 tool/update_manifest.py --dir dist --version "$version" --build "$code" \
  --github --notes-file "$notes" --out dist/update.json

if existing=$(gh release view "$tag" --json isPrerelease --jq '.isPrerelease' 2>/dev/null); then
  if [[ "$existing" != "$prerelease" || "$(git rev-parse "$tag^{commit}")" != "$GITHUB_SHA" ]]; then
    echo "::error::Existing release $tag belongs to a different commit or channel"
    exit 1
  fi
  gh release upload "$tag" dist/*.apk dist/update.json --clobber
else
  args=()
  # A pushed tag already has a target. Supplying it again can require workflows:write.
  if git show-ref --verify --quiet "refs/tags/$tag"; then
    [[ "$(git rev-parse "$tag^{commit}")" == "$GITHUB_SHA" ]] || exit 1
    args+=(--verify-tag)
  else
    args+=(--target "$GITHUB_SHA")
  fi
  if [[ "$prerelease" == true ]]; then args+=(--prerelease); fi
  if [[ -n "$(tr -d '[:space:]' < "$notes")" ]]; then
    args+=(--notes-file "$notes")
  else
    args+=(--generate-notes)
  fi
  gh release create "$tag" dist/*.apk dist/update.json --title "$title" "${args[@]}"
fi

if [[ "$tag" =~ ^v[0-9]+(\.[0-9]+)*-beta\.[0-9]+$ ]]; then
  gh api --paginate --slurp "repos/$GITHUB_REPOSITORY/releases?per_page=100" |
    jq -r '[.[][] | select(.prerelease == true and .draft == false and
      (.tag_name | test("^v[0-9]+(\\.[0-9]+)*-beta\\.[0-9]+$")))]
      | sort_by(.published_at, .id) | reverse | .[5:][] | .tag_name' |
    while IFS= read -r old; do
      removable=$(gh release view "$old" --json isPrerelease,isDraft --jq '.isPrerelease and (.isDraft | not)')
      if [[ "$removable" == true ]]; then
        gh release delete "$old" --cleanup-tag --yes
      fi
    done
fi
