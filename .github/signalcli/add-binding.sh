#!/usr/bin/env bash
# Copies the signalcli binding into a checkout of an openhab-addons release and adds it to the build.
#
# Usage: add-binding.sh <binding directory> <openhab-addons checkout>
set -euo pipefail

source_dir="$1"
target_root="$2"
target_dir="$target_root/bundles/org.openhab.binding.signalcli"

version="$(sed -n 's:^  <version>\(.*\)</version>:\1:p' "$target_root/pom.xml" | head -n 1)"

rm -rf "$target_dir"
cp -r "$source_dir" "$target_dir"
rm -rf "$target_dir/target"

sed -i "0,/<version>.*<\/version>/s//<version>${version}<\/version>/" "$target_dir/pom.xml"
perl -0pi -e 's#(\n  </modules>)#\n    <module>org.openhab.binding.signalcli</module>$1# unless /org\.openhab\.binding\.signalcli/' \
  "$target_root/bundles/pom.xml"

echo "Added signalcli binding to openHAB ${version}"
