#!/bin/sh
# Runs the @Subsystem specs (not @Pending ones) with the JUnit console launcher. The AspectJ agent lets Allure record
# @Step methods, as surefire does. Exit code: 0 if every spec passed, non-zero otherwise (a failed PostSync Job).
set -eu
cd /app
exec java \
  -javaagent:"$(ls lib/aspectjweaver-*.jar)" \
  -Dsut.tier=subsystem \
  -Dallure.results.directory="${ALLURE_RESULTS_DIR:-/results}" \
  -cp "test-classes:classes:lib/*" \
  org.junit.platform.console.ConsoleLauncher execute \
  --scan-classpath test-classes \
  --include-classname 'com\.dafywinf\.acceptance\.specs\..*Spec' \
  --include-tag subsystem \
  --exclude-tag pending \
  --fail-if-no-tests \
  --details tree \
  --disable-ansi-colors \
  "$@"
