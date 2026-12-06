#!/usr/bin/env bash
# Copies the signalcli binding into a checkout of openhab-addons 5.2.x and adapts it to openHAB 5.2,
# which uses Jetty 9 and does not provide updateStatus(ThingStatusDetail[, String]) yet.
# Classes whose Jetty API differs too much for simple replacements are taken from the oh52 directory.
#
# Usage: backport-5.2.sh <binding directory> <openhab-addons 5.2.x checkout>
set -euo pipefail

source_dir="$1"
target_root="$2"
target_dir="$target_root/bundles/org.openhab.binding.signalcli"

version="$(sed -n 's:^  <version>\(.*\)</version>:\1:p' "$target_root/pom.xml" | head -n 1)"

rm -rf "$target_dir"
cp -r "$source_dir" "$target_dir"
rm -rf "$target_dir/target"

sed -i "0,/<version>.*<\/version>/s//<version>${version}<\/version>/" \
  "$(dirname "$target_dir")/org.openhab.binding.signalcli/pom.xml"
perl -0pi -e 's#(\n  </modules>)#\n    <module>org.openhab.binding.signalcli</module>$1# unless /org\.openhab\.binding\.signalcli/' \
  "$target_root/bundles/pom.xml"

find "$target_dir/src" -name '*.java' -print0 | xargs -0 perl -0pi -e '
  s/import org\.eclipse\.jetty\.client\.(ContentResponse|Request|Response|Result);/import org.eclipse.jetty.client.api.$1;/g;
  s/import org\.eclipse\.jetty\.client\.CompletableResponseListener;/import org.eclipse.jetty.client.util.FutureResponseListener;/g;
  s/import org\.eclipse\.jetty\.client\.StringRequestContent;/import org.eclipse.jetty.client.util.StringContentProvider;/g;
  s/import org\.eclipse\.jetty\.client\.BufferingResponseListener;/import org.eclipse.jetty.client.util.BufferingResponseListener;/g;
  s/import java\.util\.concurrent\.CompletableFuture;\n//g;
  s/CompletableFuture<ContentResponse> (\w+) = new CompletableResponseListener\((\w+), (\w+)\)\s*\.send\(\);/FutureResponseListener $1 = new FutureResponseListener($2, $3);\n        $2.send($1);/g;
  s/\.headers\(h -> h\.put\(([^,]+), ([^)]+)\)\)/.header($1, $2)/g;
  s/\.body\(new StringRequestContent\(/.content(new StringContentProvider(/g;
  s/implements Response\.Listener \{/extends Response.Listener.Adapter {/g;
  s/updateStatus\(ThingStatusDetail\./updateStatus(ThingStatus.OFFLINE, ThingStatusDetail./g;
  s/updateStatus\(configurationProblem \?/updateStatus(ThingStatus.OFFLINE, configurationProblem ?/g;
'

overlay_dir="$(dirname "$0")/oh52"
cp "$overlay_dir"/RestApiWebSocket.java "$target_dir/src/main/java/org/openhab/binding/signalcli/internal/api/"

echo "Adapted signalcli binding to openHAB ${version}"
