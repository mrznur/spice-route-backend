
#!/usr/bin/env bash
# Day 2 step 1 smoke test: public feedback submission, validation, rate limiting.
# Run from the project folder:
#   bash scripts/day2-step1-smoke-test.sh

BASE=${BASE:-http://localhost:8080}
RUN=$RANDOM
JSON="Content-Type: application/json"

# Separate cookie jars:
# COOKIE        = authenticated owner
# PUBLIC_COOKIE = anonymous public feedback
COOKIE=$(mktemp)
PUBLIC_COOKIE=$(mktemp)
HEADERS=$(mktemp)

pass=0
fail=0

cleanup() {
  rm -f "$COOKIE" "$PUBLIC_COOKIE" "$HEADERS"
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

# Obtain or refresh the owner's CSRF token.
get_csrf() {
  CSRF_RESPONSE=$(curl -sS -c "$COOKIE" -b "$COOKIE" "$BASE/api/auth/csrf") || {
    echo "Cannot obtain CSRF token. Is the app running on $BASE?"
    exit 1
  }

  CSRF=$(echo "$CSRF_RESPONSE" | field token)

  if [ -z "$CSRF" ]; then
    echo "Could not read CSRF token: $CSRF_RESPONSE"
    exit 1
  fi
}

# Obtain a separate CSRF token for anonymous public feedback.
get_public_csrf() {
  PUBLIC_CSRF_RESPONSE=$(curl -sS \
    -c "$PUBLIC_COOKIE" \
    -b "$PUBLIC_COOKIE" \
    "$BASE/api/auth/csrf") || {
      echo "Cannot obtain public CSRF token."
      exit 1
    }

  PUBLIC_CSRF=$(echo "$PUBLIC_CSRF_RESPONSE" | field token)

  if [ -z "$PUBLIC_CSRF" ]; then
    echo "Could not obtain public CSRF token: $PUBLIC_CSRF_RESPONSE"
    exit 1
  fi

  PUBLIC_COOKIE_TOKEN=$(awk '$6 == "XSRF-TOKEN" {print $7}' "$PUBLIC_COOKIE" | tail -n 1)

  if [ "$PUBLIC_CSRF" != "$PUBLIC_COOKIE_TOKEN" ]; then
    echo "Public CSRF cookie/header mismatch. Stopping."
    exit 1
  fi
}

# Authenticated POST requests use the owner's cookie and CSRF token.
post() {
  curl -sS -b "$COOKIE" -c "$COOKIE" \
    -X POST "$1" \
    -H "$JSON" \
    -H "X-XSRF-TOKEN: $CSRF" \
    "${@:2}"
}

# Register a new owner.
get_csrf

EMAIL="o$RUN@test.com"

REGISTER=$(post "$BASE/api/auth/register-owner" \
  -d "{\"name\":\"Owner\",\"email\":\"$EMAIL\",\"password\":\"Password123\",\"restaurantName\":\"Restaurant $RUN\"}")

REGISTER_ID=$(echo "$REGISTER" | field id)

if [ -z "$REGISTER_ID" ]; then
  echo "Owner registration failed: $REGISTER"
  exit 1
fi

# Login separately. Authentication is stored in HttpOnly cookies.
LOGIN=$(post "$BASE/api/auth/login" \
  -d "{\"email\":\"$EMAIL\",\"password\":\"Password123\"}")

LOGIN_ID=$(echo "$LOGIN" | field id)

if [ -z "$LOGIN_ID" ]; then
  echo "Owner login failed: $LOGIN"
  exit 1
fi

# Login clears/replaces the previous CSRF token.
get_csrf

# Create the branch.
BR_RESPONSE=$(post "$BASE/api/branches" \
  -d '{"name":"Gulshan"}' \
  -w '\nHTTP_STATUS:%{http_code}')

BR=$(echo "$BR_RESPONSE" | field id)

if [ -z "$BR" ]; then
  echo "Branch creation failed:"
  echo "$BR_RESPONSE"
  exit 1
fi

# Branch creation may replace the CSRF token.
get_csrf

# Create two tables.
TABLE_RESPONSE=$(post "$BASE/api/branches/$BR/tables/bulk" \
  -d '{"count":2}' \
  -w '\nHTTP_STATUS:%{http_code}')

if ! echo "$TABLE_RESPONSE" | grep -q '"count":2'; then
  echo "Bulk table creation response:"
  echo "$TABLE_RESPONSE"
fi

# Refresh after bulk table creation.
get_csrf

# Retrieve the two QR tokens.
TJSON=$(curl -sS -b "$COOKIE" -c "$COOKIE" "$BASE/api/branches/$BR/tables")

T1=$(echo "$TJSON" | grep -o '"qrToken":"[^"]*"' | sed -n 1p | cut -d'"' -f4)
T2=$(echo "$TJSON" | grep -o '"qrToken":"[^"]*"' | sed -n 2p | cut -d'"' -f4)

if [ -z "$T1" ] || [ -z "$T2" ]; then
  echo "Could not obtain both QR tokens. Branch/table setup may have failed."
  echo "$TJSON"
  exit 1
fi

# Confirm the owner's CSRF cookie and token match.
get_csrf

COOKIE_TOKEN=$(awk '$6 == "XSRF-TOKEN" {print $7}' "$COOKIE" | tail -n 1)

if [ "$CSRF" != "$COOKIE_TOKEN" ]; then
  echo "Owner CSRF cookie/header mismatch after refresh. Stopping."
  exit 1
fi

echo "OWNER CSRF CHECK: MATCH"

# Initialize the separate anonymous CSRF cookie and token.
get_public_csrf

echo "PUBLIC CSRF CHECK BEFORE FEEDBACK: MATCH"

# Public feedback submissions use ONLY the anonymous cookie jar.
# They do not send the owner's accessToken or owner's CSRF token.
sub() {
  STATUS=$(curl -sS \
    -b "$PUBLIC_COOKIE" \
    -c "$PUBLIC_COOKIE" \
    -X POST "$BASE/api/public/feedback" \
    -H "$JSON" \
    -H "X-XSRF-TOKEN: $PUBLIC_CSRF" \
    -d "$1" \
    -D "$HEADERS" \
    -o /dev/null \
    -w "%{http_code}")

  CURL_EXIT=$?

  echo "HTTP STATUS: $STATUS (curl exit: $CURL_EXIT)" >&2
  echo "RESPONSE HEADERS:" >&2
  grep -iE '^(HTTP/|set-cookie:)' "$HEADERS" >&2 || true

  PUBLIC_COOKIE_TOKEN=$(awk '$6 == "XSRF-TOKEN" {print $7}' "$PUBLIC_COOKIE" | tail -n 1)

  if [ "$PUBLIC_CSRF" = "$PUBLIC_COOKIE_TOKEN" ]; then
    echo "PUBLIC CSRF AFTER POST: MATCH" >&2
  else
    echo "PUBLIC CSRF AFTER POST: MISMATCH" >&2
  fi

  printf '%s' "$STATUS"
}

# ---- accepted submissions on table 1 ----
check "rating-only submission, no login (201)" 201 "$(sub '{"qrToken":"'"$T1"'","rating":4}')"

check "English comment (201)" 201 "$(sub '{"qrToken":"'"$T1"'","rating":5,"comment":"Great food and friendly staff","customerName":"Karim","customerPhone":"01712345678"}')"

check "Bangla comment (201)" 201 "$(sub '{"qrToken":"'"$T1"'","rating":4,"comment":"\u0996\u09be\u09ac\u09be\u09b0 \u0996\u09c1\u09ac \u09ad\u09be\u09b2\u09cb \u099b\u09bf\u09b2"}')"

check "Banglish comment (201)" 201 "$(sub '{"qrToken":"'"$T1"'","rating":5,"comment":"khabar khub bhalo chilo"}')"

check "anonymous with name and phone supplied (201)" 201 "$(sub '{"qrToken":"'"$T1"'","rating":2,"comment":"Slow service","customerName":"Rahim","customerPhone":"01898765432","anonymous":true}')"

# ---- rejected input ----
check "rating 0 rejected (400)" 400 "$(sub '{"qrToken":"'"$T1"'","rating":0}')"

check "rating 6 rejected (400)" 400 "$(sub '{"qrToken":"'"$T1"'","rating":6}')"

check "missing rating rejected (400)" 400 "$(sub '{"qrToken":"'"$T1"'"}')"

check "invalid phone rejected (400)" 400 "$(sub '{"qrToken":"'"$T1"'","rating":3,"customerPhone":"abc"}')"

LONG=$(printf 'a%.0s' $(seq 1 1001))

check "comment over 1000 characters rejected (400)" 400 "$(sub '{"qrToken":"'"$T1"'","rating":3,"comment":"'"$LONG"'"}')"

check "malformed JSON rejected (400)" 400 "$(sub '{"qrToken":')"

check "unknown QR token (404)" 404 "$(sub '{"qrToken":"doesnotexist123","rating":3}')"

# ---- rate limit: 5 accepted per table per 10 minutes, then 429 ----
codes=""

for i in 1 2 3 4 5 6; do
  codes="$codes $(sub '{"qrToken":"'"$T2"'","rating":3}')"
done

check "table limit: five accepted, sixth blocked (429)" " 201 201 201 201 201 429" "$codes"

echo
echo "Passed: $pass   Failed: $fail"
echo
echo "Now check what was stored (copy this whole line):"
echo "docker compose exec -T db psql -U feedback -d feedback_prod_test -c \"select rating, language, is_anonymous, customer_name, customer_phone, left(comment,28) as comment from feedbacks order by created_at desc limit 12;\""

[ "$fail" -eq 0 ]
