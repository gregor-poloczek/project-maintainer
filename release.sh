#!/usr/bin/env bash
set -e  # exit on error

# --- validate parameters ---
if [ "$#" -ne 2 ]; then
  echo "Usage: $0 <release-version> <next-snapshot-version>"
  echo "Example: $0 1.2.3 1.2.4-SNAPSHOT"
  exit 1
fi

RELEASE_VERSION=$1
NEXT_VERSION=$2

echo "Release version: $RELEASE_VERSION"
echo "Next snapshot version: $NEXT_VERSION"

RELEASE_BRANCH=main

# --- ensure releasing from the release branch ---
CURRENT_BRANCH=$(git rev-parse --abbrev-ref HEAD)
if [ "$CURRENT_BRANCH" != "$RELEASE_BRANCH" ]; then
  echo "ERROR: Releases are made from '${RELEASE_BRANCH}', but the current branch is '${CURRENT_BRANCH}'."
  exit 1
fi

# --- ensure working tree is clean (including untracked files) ---
if [ -n "$(git status --porcelain)" ]; then
  echo "ERROR: Working tree is not clean. Please commit or stash changes first."
  exit 1
fi

# --- ensure the release branch is in sync with origin ---
echo "➡️ Fetching origin..."
git fetch origin "${RELEASE_BRANCH}"
if [ "$(git rev-parse HEAD)" != "$(git rev-parse "origin/${RELEASE_BRANCH}")" ]; then
  echo "ERROR: '${RELEASE_BRANCH}' is not in sync with 'origin/${RELEASE_BRANCH}'. Please pull or push first."
  exit 1
fi

# --- ensure the build and all tests pass ---
echo "➡️ Building and testing..."
mvn -B clean test

# --- set release version ---
echo "➡️ Setting release version..."
mvn -B versions:set -DnewVersion=${RELEASE_VERSION}
mvn -B versions:commit

# --- commit ---
git add -A
git commit -m "Release ${RELEASE_VERSION}"

# --- create tag (without 'v') ---
git tag -a "${RELEASE_VERSION}" -m "Release ${RELEASE_VERSION}"

# --- set next snapshot version ---
echo "➡️ Setting next snapshot version..."
mvn -B versions:set -DnewVersion=${NEXT_VERSION}
mvn -B versions:commit

# --- commit ---
git add -A
git commit -m "Bump version to ${NEXT_VERSION}"

# --- push commits and tag ---
echo "➡️ Pushing changes and tag..."
git push origin HEAD
git push origin "${RELEASE_VERSION}"

echo "Done!"
