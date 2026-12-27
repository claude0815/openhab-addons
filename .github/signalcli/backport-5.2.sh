#!/usr/bin/env bash
# Copies the signalcli binding into a checkout of openhab-addons 5.2.x and adapts it to openHAB 5.2,
# which uses Jetty 9 and does not provide updateStatus(ThingStatusDetail[, String]) yet.
# Classes whose Jetty API differs too much for simple replacements are taken from the oh52 directory.
#
# Usage: backport-5.2.sh <binding directory> <openhab-addons 5.2.x checkout>
set -euo pipefail

script_dir="$(dirname "$0")"
target_dir="$2/bundles/org.openhab.binding.signalcli"

bash "$script_dir/add-binding.sh" "$1" "$2"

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

cp "$script_dir/oh52/RestApiWebSocket.java" "$target_dir/src/main/java/org/openhab/binding/signalcli/internal/api/"

echo "Adapted signalcli binding to openHAB 5.2"
