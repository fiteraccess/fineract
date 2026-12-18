#!/usr/bin/env bash
# Fiter fork: fails when code logs untrusted data without neutralisation (CWE-117, log forging).
#
# Builds a CodeQL database by tracing a compile of main and test code, then runs the queries in
# .github/codeql/fiter-java. Any result fails the run. Used by the GitHub workflow
# .github/workflows/log-forging-scan.yml and the Azure pipeline .azure-pipelines/log-forging-scan.yml;
# it also runs locally (JDK 25 on the PATH or in JAVA_HOME).
#
# Environment:
#   CODEQL        path to an existing codeql binary (otherwise the pinned bundle is downloaded)
#   SCAN_WORK_DIR where the bundle, database and results go; must be outside the build directories,
#                 which the traced build cleans (default: a temporary directory, removed afterwards)
#   SCAN_GRADLE_WORKERS, SCAN_GRADLE_HEAP  build parallelism and heap (default: 1 and 2g, aimed at a
#                 7 GB hosted runner; each compiler fork also takes up to 2 GB, see build.gradle)
set -euo pipefail

CODEQL_BUNDLE_VERSION=2.27.7
ROOT=$(cd "$(dirname "$0")/../.." && pwd -P)
if [ -n "${SCAN_WORK_DIR:-}" ]; then
  WORK="$SCAN_WORK_DIR"
  mkdir -p "$WORK"
else
  WORK=$(mktemp -d)
  trap 'rm -rf -- "$WORK"' EXIT
fi
WORK=$(realpath -e -- "$WORK")
case "$WORK/" in
  "$ROOT"/*) echo "SCAN_WORK_DIR must be outside the repository: the traced build runs clean" >&2; exit 2 ;;
esac
WORKERS=${SCAN_GRADLE_WORKERS:-1}
HEAP=${SCAN_GRADLE_HEAP:-2g}

if [ -z "${CODEQL:-}" ]; then
  if [ ! -x "$WORK/codeql/codeql" ]; then
    echo "Downloading CodeQL bundle $CODEQL_BUNDLE_VERSION"
    curl -sSfL "https://github.com/github/codeql-action/releases/download/codeql-bundle-v$CODEQL_BUNDLE_VERSION/codeql-bundle-linux64.tar.gz" \
      | tar -xz -C "$WORK"
  fi
  CODEQL="$WORK/codeql/codeql"
fi

# The generated API clients, integration tests and e2e tests are not compiled: they need the OpenAPI
# client generation, which is not part of the application code being checked.
"$CODEQL" database create "$WORK/db" --language=java --overwrite --source-root="$ROOT" --ram=3000 \
  --command="./gradlew --no-daemon --no-build-cache --max-workers=$WORKERS -Dorg.gradle.jvmargs=-Xmx$HEAP -PcargoDisabled clean compileJava compileTestJava \
    -x :fineract-client:compileJava -x :fineract-client-feign:compileJava -x :fineract-client:buildJavaSdk -x :fineract-client-feign:buildJavaSdk \
    -x :fineract-client:compileTestJava -x :fineract-client-feign:compileTestJava \
    -x :integration-tests:compileJava -x :integration-tests:compileTestJava \
    -x :fineract-e2e-tests-core:compileJava -x :fineract-e2e-tests-core:compileTestJava \
    -x :fineract-e2e-tests-runner:compileJava -x :fineract-e2e-tests-runner:compileTestJava"

"$CODEQL" database analyze "$WORK/db" "$ROOT/.github/codeql/fiter-java" --format=sarif-latest --output="$WORK/results.sarif" \
  --ram=5000 --rerun

python3 -I - "$WORK/results.sarif" "$ROOT" <<'PY'
import json, sys
results = [r for run in json.load(open(sys.argv[1]))["runs"] for r in run["results"]]
for r in results:
    loc = r["locations"][0]["physicalLocation"]
    print(f'{loc["artifactLocation"]["uri"]}:{loc["region"]["startLine"]}: {r["message"]["text"]} [{r["ruleId"]}]')
if results:
    print(f"\n{len(results)} log forging finding(s). Log untrusted values through "
          "org.apache.fineract.infrastructure.core.logging.SafeLogger, with a constant format string.")
    sys.exit(1)
print("No log forging findings.")
PY
