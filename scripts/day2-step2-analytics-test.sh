
#!/usr/bin/env bash
# Analytics and feedback inbox API smoke test.
# Requires the backend running with the LOCAL profile on localhost:8080.
# Creates uniquely named test accounts and data; these remain in the database.

set -u

BASE=${BASE:-http://localhost:8080}
RUN=$RANDOM
TODAY=$(date +%F)
JSON="Content-Type: application/json"

COOKIE_A=$(mktemp)
COOKIE_B=$(mktemp)
COOKIE_M=$(mktemp)
PUBLIC_COOKIE=$(mktemp)

pass=0
fail=0

cleanup() {
  rm -f "$COOKIE_A" "$COOKIE_B" "$COOKIE_M" "$PUBLIC_COOKIE"
}
trap cleanup EXIT

check() {
  if [ "$2" = "$3" ]; then
    echo "PASS  $1"
    pass=$((pass+1))
  else
    echo "FAIL  $1 (expected: $2, got: $3)"
    fail=$((fail+1))
  fi
}

field() {
  grep -o "\"$1\":\"[^\"]*\"" | head -1 | cut -d'"' -f4
}

get_csrf() {
  local jar="$1"
  local response

  response=$(curl -sS -c "$jar" -b "$jar" "$BASE/api/auth/csrf") || return 1
  echo "$response" | field token
}

post() {
  local jar="$1"
  local csrf="$2"
  local path="$3"
  local body="$4"

  curl -sS -b "$jar" -c "$jar" \
    -X POST "$BASE$path" \
    -H "$JSON" \
    -H "X-XSRF-TOKEN: $csrf" \
    -d "$body"
}

get() {
  curl -sS -b "$1" -c "$1" "$BASE$2"
}

gcode() {
  curl -sS -b "$1" -o /dev/null -w "%{http_code}" "$BASE$2"
}

setup_owner() {
  local jar="$1"
  local suffix="$2"
  local email="owner${suffix}${RUN}@test.com"
  local csrf response

  csrf=$(get_csrf "$jar")
  if [ -z "$csrf" ]; then
    echo "Could not obtain CSRF token."
    exit 1
  fi

  response=$(post "$jar" "$csrf" "/api/auth/register-owner" \
    "{\"name\":\"Owner $suffix\",\"email\":\"$email\",\"password\":\"Password123\",\"restaurantName\":\"Analytics Test $suffix $RUN\"}")

  if [ -z "$(echo "$response" | field id)" ]; then
    echo "Owner registration failed: $response"
    exit 1
  fi

  csrf=$(get_csrf "$jar")
  response=$(post "$jar" "$csrf" "/api/auth/login" \
    "{\"email\":\"$email\",\"password\":\"Password123\"}")

  if [ -z "$(echo "$response" | field id)" ]; then
    echo "Owner login failed: $response"
    exit 1
  fi
}

echo "Checking backend at $BASE"

if ! curl -fsS "$BASE/actuator/health" >/dev/null; then
  echo "Backend health check failed. Start the backend with the local profile."
  exit 1
fi

setup_owner "$COOKIE_A" a
setup_owner "$COOKIE_B" b

# Create two branches for owner A.
CSRF_A=$(get_csrf "$COOKIE_A")
BR1=$(post "$COOKIE_A" "$CSRF_A" "/api/branches" '{"name":"Gulshan"}' | field id)

CSRF_A=$(get_csrf "$COOKIE_A")
BR2=$(post "$COOKIE_A" "$CSRF_A" "/api/branches" '{"name":"Banani"}' | field id)

if [ -z "$BR1" ] || [ -z "$BR2" ]; then
  echo "Branch setup failed. Stopping."
  exit 1
fi

# Create tables.
CSRF_A=$(get_csrf "$COOKIE_A")
post "$COOKIE_A" "$CSRF_A" "/api/branches/$BR1/tables/bulk" '{"count":2}' >/dev/null

CSRF_A=$(get_csrf "$COOKIE_A")
post "$COOKIE_A" "$CSRF_A" "/api/branches/$BR2/tables/bulk" '{"count":1}' >/dev/null

T1_JSON=$(get "$COOKIE_A" "/api/branches/$BR1/tables")
T2_JSON=$(get "$COOKIE_A" "/api/branches/$BR2/tables")

T1=$(echo "$T1_JSON" | grep -o '"qrToken":"[^"]*"' | head -1 | cut -d'"' -f4)
T1ID=$(echo "$T1_JSON" | grep -o '"id":"[^"]*"' | head -1 | cut -d'"' -f4)
T2=$(echo "$T2_JSON" | field qrToken)
T2ID=$(echo "$T2_JSON" | field id)

if [ -z "$T1" ] || [ -z "$T2" ] || [ -z "$T1ID" ] || [ -z "$T2ID" ]; then
  echo "Could not retrieve test table information."
  exit 1
fi

# Separate anonymous cookie jar and CSRF token.
CSRF_PUBLIC=$(get_csrf "$PUBLIC_COOKIE")
if [ -z "$CSRF_PUBLIC" ]; then
  echo "Could not obtain public CSRF token."
  exit 1
fi

sub() {
  curl -sS -b "$PUBLIC_COOKIE" -c "$PUBLIC_COOKIE" \
    -X POST "$BASE/api/public/feedback" \
    -H "$JSON" \
    -H "X-XSRF-TOKEN: $CSRF_PUBLIC" \
    -d "$1" \
    -o /dev/null -w "%{http_code}"
}

# Five known feedback records.
ok=yes
for body in \
  '{"qrToken":"'"$T1"'","rating":5,"comment":"Great food"}' \
  '{"qrToken":"'"$T1"'","rating":4}' \
  '{"qrToken":"'"$T1"'","rating":5}' \
  '{"qrToken":"'"$T2"'","rating":2,"comment":"Slow service"}' \
  '{"qrToken":"'"$T2"'","rating":1}'; do
  [ "$(sub "$body")" = "201" ] || ok=no
done
check "five feedbacks submitted" yes "$ok"

has() {
  case "$2" in *"$3"*) result=yes;; *) result=no;; esac
  check "$1" "$4" "$result"
}

# ---- feedback inbox filters ----
F=$(get "$COOKIE_A" "/api/feedback")
has "inbox returns five feedback records" "$F" '"totalElements":5' yes

has "inbox filter by first table" \
  "$(get "$COOKIE_A" "/api/feedback?tableId=$T1ID")" \
  '"totalElements":3' yes

has "inbox filter by second table" \
  "$(get "$COOKIE_A" "/api/feedback?tableId=$T2ID")" \
  '"totalElements":2' yes

has "inbox filter by English" \
  "$(get "$COOKIE_A" "/api/feedback?language=en")" \
  '"totalElements":5' yes

has "inbox filter by Bangla returns zero" \
  "$(get "$COOKIE_A" "/api/feedback?language=bn")" \
  '"totalElements":0' yes

has "inbox combined table and language filters" \
  "$(get "$COOKIE_A" "/api/feedback?tableId=$T1ID&language=%20EN%20")" \
  '"totalElements":3' yes

check "inbox rejects unsupported language (400)" \
  400 "$(gcode "$COOKIE_A" "/api/feedback?language=fr")"

# ---- analytics summary ----
S=$(get "$COOKIE_A" "/api/analytics/summary")

has "summary total is 5" "$S" '"total":5' yes
has "summary average is 3.4" "$S" '"averageRating":3.4' yes
has "two comments" "$S" '"withComments":2' yes
has "star counts are correct" "$S" '"ratingCounts":{"1":1,"2":1,"3":0,"4":1,"5":2}' yes

# ---- analytics filters ----
has "filter by branch" "$(get "$COOKIE_A" "/api/analytics/summary?branchId=$BR1")" '"total":3' yes
has "minimum rating filter" "$(get "$COOKIE_A" "/api/analytics/summary?minRating=4")" '"total":3' yes
has "maximum rating filter" "$(get "$COOKIE_A" "/api/analytics/summary?maxRating=2")" '"total":2' yes

EMPTY=$(get "$COOKIE_A" "/api/analytics/summary?branchId=$BR2&minRating=4")
has "combined filters return zero" "$EMPTY" '"total":0' yes
has "empty average is null" "$EMPTY" '"averageRating":null' yes

has "filter by table" "$(get "$COOKIE_A" "/api/analytics/summary?tableId=$T1ID")" '"total":3' yes
has "date from today" "$(get "$COOKIE_A" "/api/analytics/summary?from=$TODAY")" '"total":5' yes
has "today-only date range" "$(get "$COOKIE_A" "/api/analytics/summary?from=$TODAY&to=$TODAY")" '"total":5' yes
has "future date range is empty" "$(get "$COOKIE_A" "/api/analytics/summary?from=2099-01-01")" '"total":0' yes
has "past date range is empty" "$(get "$COOKIE_A" "/api/analytics/summary?to=2000-01-01")" '"total":0' yes

# ---- invalid analytics input ----
check "min rating greater than max (400)" 400 "$(gcode "$COOKIE_A" "/api/analytics/summary?minRating=5&maxRating=1")"
check "rating outside range (400)" 400 "$(gcode "$COOKIE_A" "/api/analytics/summary?minRating=9")"
check "from after to (400)" 400 "$(gcode "$COOKIE_A" "/api/analytics/summary?from=2026-02-01&to=2026-01-01")"
check "invalid date (400)" 400 "$(gcode "$COOKIE_A" "/api/analytics/summary?from=not-a-date")"
check "invalid trend interval (400)" 400 "$(gcode "$COOKIE_A" "/api/analytics/trend?interval=year")"

# ---- trend ----
TR=$(get "$COOKIE_A" "/api/analytics/trend")
check "trend has 30 daily points" 30 "$(echo "$TR" | grep -o '"period"' | wc -l | tr -d ' ')"
has "trend includes today's five feedbacks" "$TR" '"count":5' yes
has "branch-filtered trend" "$(get "$COOKIE_A" "/api/analytics/trend?branchId=$BR2")" '"count":2' yes
has "weekly trend" "$(get "$COOKIE_A" "/api/analytics/trend?interval=week")" '"count":5' yes
has "monthly trend" "$(get "$COOKIE_A" "/api/analytics/trend?interval=month")" '"count":5' yes

# ---- branch comparison ----
BRN=$(get "$COOKIE_A" "/api/analytics/branches")
has "Gulshan has three feedbacks" "$BRN" '"branchName":"Gulshan","count":3' yes
has "Banani has two feedbacks" "$BRN" '"branchName":"Banani","count":2' yes

# ---- manager setup and analytics scope ----
CSRF_A=$(get_csrf "$COOKIE_A")
post "$COOKIE_A" "$CSRF_A" "/api/managers" \
  "{\"name\":\"Analytics Manager\",\"email\":\"manager${RUN}@test.com\",\"password\":\"Password123\",\"branchIds\":[\"$BR1\"]}" >/dev/null

CSRF_M=$(get_csrf "$COOKIE_M")
MANAGER_EMAIL="manager${RUN}@test.com"
LOGIN_M=$(post "$COOKIE_M" "$CSRF_M" "/api/auth/login" \
  "{\"email\":\"$MANAGER_EMAIL\",\"password\":\"Password123\"}")

if [ -z "$(echo "$LOGIN_M" | field id)" ]; then
  echo "Manager login failed: $LOGIN_M"
  exit 1
fi

has "manager sees only assigned branch feedback" "$(get "$COOKIE_M" "/api/analytics/summary")" '"total":3' yes

MB=$(get "$COOKIE_M" "/api/analytics/branches")
has "manager sees Gulshan" "$MB" Gulshan yes
has "manager cannot see Banani" "$MB" Banani no

check "manager cannot filter unassigned branch (404)" 404 "$(gcode "$COOKIE_M" "/api/analytics/summary?branchId=$BR2")"
check "manager cannot filter unassigned table (404)" 404 "$(gcode "$COOKIE_M" "/api/analytics/summary?tableId=$T2ID")"
has "manager trend is branch-scoped" "$(get "$COOKIE_M" "/api/analytics/trend")" '"count":3' yes

# ---- feedback inbox access control ----
has "manager inbox sees only assigned branch feedback" \
  "$(get "$COOKIE_M" "/api/feedback")" \
  '"totalElements":3' yes

has "manager inbox sees assigned branch table" \
  "$(get "$COOKIE_M" "/api/feedback?tableId=$T1ID")" \
  '"totalElements":3' yes

check "manager inbox cannot filter unassigned branch (404)" \
  404 "$(gcode "$COOKIE_M" "/api/feedback?branchId=$BR2")"

check "manager inbox cannot filter unassigned table (404)" \
  404 "$(gcode "$COOKIE_M" "/api/feedback?tableId=$T2ID")"

# ---- tenant isolation ----
has "owner B sees no owner A feedback" \
  "$(get "$COOKIE_B" "/api/analytics/summary")" \
  '"total":0' yes

check "owner B branch comparison is empty" "[]" \
  "$(get "$COOKIE_B" "/api/analytics/branches")"

check "owner B cannot filter owner A branch (404)" \
  404 "$(gcode "$COOKIE_B" "/api/analytics/summary?branchId=$BR1")"

check "owner B cannot filter owner A table (404)" \
  404 "$(gcode "$COOKIE_B" "/api/analytics/summary?tableId=$T1ID")"

has "owner B inbox sees no owner A feedback" \
  "$(get "$COOKIE_B" "/api/feedback")" \
  '"totalElements":0' yes

check "owner B inbox cannot filter owner A branch (404)" \
  404 "$(gcode "$COOKIE_B" "/api/feedback?branchId=$BR1")"

check "owner B inbox cannot filter owner A table (404)" \
  404 "$(gcode "$COOKIE_B" "/api/feedback?tableId=$T1ID")"

# ---- unauthenticated access ----
check "analytics without login (401)" \
  401 "$(curl -sS -o /dev/null -w "%{http_code}" "$BASE/api/analytics/summary")"

check "feedback inbox without login (401)" \
  401 "$(curl -sS -o /dev/null -w "%{http_code}" "$BASE/api/feedback")"

echo
echo "Passed: $pass   Failed: $fail"
[ "$fail" -eq 0 ]
cat src/main/java/com/spiceroute/feedback/auth/AuthController.java