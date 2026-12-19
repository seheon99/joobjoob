#!/bin/sh
set -eu

hooks_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
test_dir=$(mktemp -d)
trap 'rm -rf "$test_dir"' EXIT

git init -q --bare "$test_dir/remote.git"
git init -q -b quick-forest "$test_dir/local"
cd "$test_dir/local"
git -c user.name=Test -c user.email=test@example.com -c core.hooksPath=/dev/null \
    commit -q --allow-empty -m test
git config core.hooksPath "$hooks_dir"
git remote add origin "$test_dir/remote.git"

accept() {
    if ! output=$(git push origin "$@" 2>&1); then
        printf 'Expected push to succeed (%s):\n%s\n' "$*" "$output" >&2
        exit 1
    fi
}

reject() {
    if output=$(git push origin "$@" 2>&1); then
        printf 'Expected push to fail (%s)\n' "$*" >&2
        exit 1
    fi

    for expected in '{prefix}/{issue}/{title}' feature fix refactor docs ci chore; do
        printf '%s\n' "$output" | grep -Fq "$expected" || {
            printf 'Missing %s in push rejection:\n%s\n' "$expected" "$output" >&2
            exit 1
        }
    done
}

reject HEAD:refs/heads/quick-forest
accept HEAD:refs/heads/feature/141/show-next-feed-card

for prefix in fix refactor docs ci chore; do
    accept "HEAD:refs/heads/$prefix/143/check-branch-name"
done

for branch in task/143/retired design/143/retired fix/missing-issue docs/abc/title ci/143 chore/143/two/segments; do
    reject "HEAD:refs/heads/$branch"
done

reject HEAD:refs/heads/fix/143/valid-in-batch HEAD:refs/heads/invalid-in-batch
accept HEAD:refs/heads/main HEAD:refs/heads/evidence/143/run HEAD:refs/tags/v1
git push -q --no-verify origin HEAD:refs/heads/legacy-branch
accept :refs/heads/legacy-branch
