#!/usr/bin/env bash
# Story 0322: writes recorded AI calls as evaluation cases. Reads the database, changes nothing.
#   scripts/export-ai-cases.sh OUTPUT_DIR [CALL_ID...]      without a call id, every record is exported
set -euo pipefail

[[ $# -ge 1 ]] || { echo "usage: $0 OUTPUT_DIR [CALL_ID...]" >&2; exit 2; }
out=$(realpath -m "$1")
shift
root=$(cd "$(dirname "$0")/.." && pwd)

where="sent_reported"
if [[ $# -gt 0 ]]; then
    for id in "$@"; do
        [[ $id =~ ^[0-9a-fA-F-]{36}$ ]] || { echo "not a call id: $id" >&2; exit 2; }
    done
    ids=$(printf "'%s'," "$@")
    where="$where AND call_id IN (${ids%,})"
fi

query="SELECT json_build_object('id', call_id, 'phase', phase, 'mode', research_mode, 'message', message)
       FROM ai_interpretation_calls WHERE $where ORDER BY submitted_at"

docker exec market-intelligence-postgres \
    sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "$1"' sh "$query" |
    PYTHONPATH="$root/ai-engine" python3 -m app.evaluation.export --out "$out"
