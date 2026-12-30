#!/usr/bin/env bash
# Runs a Maven build for the CI and retries it only when the failure comes from
# downloading something. A failing test, coverage check or compilation error is
# reported at once: running it again would triple the wait and could hide an
# unstable test.
#
# Usage: ci-verify-module.sh <maven command> [maven arguments...]
set -uo pipefail

max_attempts="${CI_VERIFY_MAX_ATTEMPTS:-3}"
retry_delay="${CI_VERIFY_RETRY_DELAY:-10}"
log="$(mktemp)"
trap 'rm -f "${log}"' EXIT

download_failure='^\[(ERROR|FATAL)\].*(Could not transfer artifact|Could not resolve dependencies|could not be resolved|Failed to read artifact descriptor|Non-resolvable (parent|import) POM)|ContainerFetchException'

is_download_failure() {
  # Maven never started: the wrapper could not download it.
  grep -q 'Scanning for projects' "${log}" || return 0
  grep -qE "${download_failure}" "${log}"
}

for ((attempt = 1; attempt <= max_attempts; attempt++)); do
  "$@" 2>&1 | tee "${log}"
  status="${PIPESTATUS[0]}"
  if [[ "${status}" -eq 0 ]]; then
    exit 0
  fi
  if ! is_download_failure; then
    echo "The build itself failed (test, coverage or compilation). Not retrying."
    exit "${status}"
  fi
  if ((attempt < max_attempts)); then
    echo "Download failure on attempt ${attempt}/${max_attempts}. Retrying in ${retry_delay}s."
    sleep "${retry_delay}"
  fi
done
exit "${status}"
