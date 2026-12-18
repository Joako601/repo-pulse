#!/usr/bin/env bash
# Renames the project everywhere: Gradle, Java packages, main class, database, Docker and docs.
# Usage:   scripts/rename-project.sh <new-name> <new.base.package>
# Example: scripts/rename-project.sh merge-radar com.acme.mergeradar
set -euo pipefail

if [[ $# -ne 2 ]]; then
    sed -n '2,4s/^# //p' "$0" >&2
    exit 2
fi
new_name=$1
new_package=$2
[[ $new_name =~ ^[a-z][a-z0-9]*(-[a-z0-9]+)*$ ]] || { echo "Name must be kebab-case: $new_name" >&2; exit 2; }
[[ $new_package =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$ ]] || { echo "Invalid package: $new_package" >&2; exit 2; }

cd "$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
[[ -z $(git status --porcelain) ]] || { echo "Commit or stash your changes first." >&2; exit 1; }

property() { sed -n "s/^$1=//p" gradle.properties; }
pascal() { local part out=""; for part in ${1//-/ }; do out+=${part^}; done; echo "$out"; }

old_name=$(property projectName)
old_package=$(property basePackage)
old_group=$(property group)
old_class=$(pascal "$old_name")
new_class=$(pascal "$new_name")

# Move each source root through a temporary directory, so nested packages do not collide.
for root in src/main/java src/test/java; do
    git mv "$root/${old_package//.//}" "$root/__renaming__"
    mkdir -p "$root/$(dirname "${new_package//.//}")"
    git mv "$root/__renaming__" "$root/${new_package//.//}"
done
git ls-files "src/*$old_class*" | while read -r file; do
    git mv "$file" "$(dirname "$file")/$(basename "$file" | sed "s/$old_class/$new_class/")"
done

# Most specific first: package, class prefix, kebab-case name, compact name (database). Goes
# through placeholders so a new name that contains the old one is not replaced twice.
git ls-files -z | grep -zvE '\.jar$|^gradlew|^scripts/rename-project\.sh$' | xargs -0 sed -i \
    -e "s/^group=${old_group//./\\.}$/group=${new_package%.*}/" \
    -e "s/${old_package//./\\.}/@@PACKAGE@@/g" \
    -e "s/$old_class/@@CLASS@@/g" \
    -e "s/$old_name/@@NAME@@/g" \
    -e "s/${old_name//-/}/@@COMPACT@@/g" \
    -e "s/@@PACKAGE@@/$new_package/g" \
    -e "s/@@CLASS@@/$new_class/g" \
    -e "s/@@NAME@@/$new_name/g" \
    -e "s/@@COMPACT@@/${new_name//-/}/g"

find src -type d -empty -delete
echo "Renamed $old_name ($old_package) to $new_name ($new_package)."
echo "Check with ./gradlew build, then commit. The local database name changed too."
