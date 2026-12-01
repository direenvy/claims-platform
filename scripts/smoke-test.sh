#!/usr/bin/env bash
#
# Walks a claim through its whole life against a running API, and checks that the
# refusals actually refuse.
#
# This is not a substitute for tests — it is the fastest way for a reviewer to see the
# system work, and it doubles as executable documentation of the API. The lifecycle
# rules themselves are covered by unit tests that need no infrastructure.
#
# Usage:  ./scripts/smoke-test.sh [base-url]
# Needs:  a running API (default http://localhost:8080), curl, python

set -euo pipefail

BASE="${1:-http://localhost:8080}"
CLAIMANT_EMAIL="a.claimant@example.com"
OFFICER_ID="officer-7"

claimant=(-H "X-User-Id: ${CLAIMANT_EMAIL}" -H "X-User-Role: CLAIMANT")
officer=(-H "X-User-Id: ${OFFICER_ID}" -H "X-User-Role: OFFICER")
json=(-H "Content-Type: application/json")

errfile="$(mktemp)"
trap 'rm -f "${errfile}"' EXIT

say() { printf '\n== %s\n' "$1"; }

# Pulls one field out of a JSON response on stdin, e.g. field "['status']"
field() { python -c "import json,sys; print(json.load(sys.stdin)$1)"; }

# Asserts the HTTP status of a request, printing the error body when it differs.
expect_status() {
    local expected="$1" actual="$2"
    if [ "${actual}" != "${expected}" ]; then
        echo "FAILED: expected HTTP ${expected}, got ${actual}"
        cat "${errfile}" 2>/dev/null || true
        exit 1
    fi
    echo "HTTP ${actual} as expected"
}

incident_at="$(date -u -d '2 days ago' '+%Y-%m-%dT%H:%M:%SZ')"
due_at="$(date -u -d '7 days' '+%Y-%m-%dT%H:%M:%SZ')"

say "Claimant reports a motor incident"
submission=$(curl -sS -X POST "${BASE}/api/claims" "${claimant[@]}" "${json[@]}" \
    -H "Idempotency-Key: smoke-$(date +%s)" --data @- <<EOF
{
  "market": "MY",
  "productLine": "MOTOR",
  "policyNumber": "POL-00099",
  "claimantName": "A. Claimant",
  "claimantEmail": "${CLAIMANT_EMAIL}",
  "claimantPhone": "+60123456789",
  "incidentAt": "${incident_at}",
  "incidentDescription": "Rear-ended at a junction",
  "incidentLocation": "Kuala Lumpur"
}
EOF
)
reference="$(echo "${submission}" | field "['reference']")"
echo "reference : ${reference}"
echo "status    : $(echo "${submission}" | field "['status']")"
echo "reserve   : $(echo "${submission}" | field "['reserveAmount']") $(echo "${submission}" | field "['currency']")"

say "Claimant tracks it"
curl -sS "${BASE}/api/claims/${reference}" "${claimant[@]}" | field "['status']"

say "Settling before assessment is refused, and the error says what IS allowed"
code=$(curl -sS -o "${errfile}" -w '%{http_code}' \
    -X POST "${BASE}/api/officer/claims/${reference}/settlement" "${officer[@]}" "${json[@]}" \
    -d '{"amount": 5000.00, "notes": "too early"}')
python -m json.tool < "${errfile}"
expect_status 409 "${code}"

say "Officer takes ownership"
curl -sS -X POST "${BASE}/api/officer/claims/${reference}/assignment" "${officer[@]}" | field "['status']"

say "Officer asks the claimant for the police report"
curl -sS -X POST "${BASE}/api/officer/claims/${reference}/information-requests" \
    "${officer[@]}" "${json[@]}" \
    -d "{\"prompt\": \"Please upload the police report\", \"dueAt\": \"${due_at}\"}" \
    | python -c "import json,sys; d=json.load(sys.stdin); print(d['status'], 'awaitingClaimant =', d['awaitingClaimant'])"

say "Claimant answers"
curl -sS -X POST "${BASE}/api/claims/${reference}/information" "${claimant[@]}" "${json[@]}" \
    -d '{"response": "Report attached, incident number 12345"}' | field "['status']"

say "Officer assesses and revises the reserve"
curl -sS -X POST "${BASE}/api/officer/claims/${reference}/assessment" "${officer[@]}" "${json[@]}" \
    -d '{"reserveAmount": 7500.00, "notes": "Repairer quote accepted"}' | field "['status']"

say "Officer settles"
curl -sS -X POST "${BASE}/api/officer/claims/${reference}/settlement" "${officer[@]}" "${json[@]}" \
    -d '{"amount": 7250.50, "notes": "Agreed with claimant"}' | field "['status']"

say "Final state and full timeline"
curl -sS "${BASE}/api/officer/claims/${reference}" "${officer[@]}" | python -c "
import json, sys
claim = json.load(sys.stdin)
print('reference  :', claim['reference'])
print('status     :', claim['status'], ' allowed:', claim['allowedActions'])
print('reserve    :', claim['reserveAmount'], claim['currency'])
print('settlement :', claim['settlementAmount'], claim['currency'])
print('timeline   :')
for e in claim['timeline']:
    print('  %2d  %-22s %-14s -> %-14s  %-24s %s' % (
        e['sequence'], e['type'], e['fromStatus'] or '-', e['toStatus'],
        e['actorId'], e['amount'] if e['amount'] is not None else ''))
"

say "A retried submission returns the SAME claim, not a second one"
# Regression guard: this path was broken once and the happy path did not notice, because
# a fresh key per run never exercises the replay branch. Same key twice, deliberately.
retry_key="smoke-retry-$(date +%s)"
retry_body=$(cat <<EOF
{
  "market": "SG",
  "productLine": "PROPERTY",
  "policyNumber": "POL-55555",
  "claimantName": "B. Claimant",
  "claimantEmail": "b.retry@example.com",
  "incidentAt": "${incident_at}",
  "incidentDescription": "Storm damage to roof",
  "incidentLocation": "Singapore"
}
EOF
)
submit_retry() {
    curl -sS -X POST "${BASE}/api/claims" \
        -H "X-User-Id: b.retry@example.com" -H "X-User-Role: CLAIMANT" "${json[@]}" \
        -H "Idempotency-Key: ${retry_key}" -d "${retry_body}"
}
first_ref="$(submit_retry | field "['reference']")"
second_ref="$(submit_retry | field "['reference']")"
echo "first: ${first_ref}   second: ${second_ref}"
if [ "${first_ref}" != "${second_ref}" ]; then
    echo "FAILED: the retry created a different claim"
    exit 1
fi
count="$(curl -sS "${BASE}/api/claims/mine" \
    -H "X-User-Id: b.retry@example.com" -H "X-User-Role: CLAIMANT" \
    | python -c "import json,sys; print(len(json.load(sys.stdin)))")"
echo "claims on record for that claimant: ${count}"
if [ "${count}" != "1" ]; then
    echo "FAILED: expected exactly 1 claim, found ${count}"
    exit 1
fi

say "A claimant cannot read someone else's claim: 404, not 403"
code=$(curl -sS -o "${errfile}" -w '%{http_code}' "${BASE}/api/claims/${reference}" \
    -H "X-User-Id: someone.else@example.com" -H "X-User-Role: CLAIMANT")
expect_status 404 "${code}"

say "A claimant cannot use the officer endpoints: 403"
code=$(curl -sS -o "${errfile}" -w '%{http_code}' \
    -X POST "${BASE}/api/officer/claims/${reference}/assignment" "${claimant[@]}")
expect_status 403 "${code}"

say "An unidentified caller is rejected: 401"
code=$(curl -sS -o "${errfile}" -w '%{http_code}' "${BASE}/api/claims/mine")
expect_status 401 "${code}"

printf '\nSmoke test passed.\n'
