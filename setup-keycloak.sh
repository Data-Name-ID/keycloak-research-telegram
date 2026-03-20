#!/usr/bin/env bash
set -euo pipefail

KC_URL="${KC_URL:-http://localhost:8080}"
KC_ADMIN="${KC_ADMIN:-admin}"
KC_ADMIN_PASSWORD="${KC_ADMIN_PASSWORD:-admin}"
REALM="genocide-portal"
COMPOSE_FILE="$(dirname "$0")/docker-compose.yml"

echo "==> Waiting for Keycloak to become ready..."
until curl -sf "${KC_URL}/realms/master" > /dev/null 2>&1; do
    sleep 2
done
echo "==> Keycloak is ready"

echo "==> Disabling SSL requirement on master realm (dev only)..."
docker compose -f "${COMPOSE_FILE}" exec -T keycloak \
    /opt/keycloak/bin/kcadm.sh config credentials \
    --server http://localhost:8080 --realm master \
    --user "${KC_ADMIN}" --password "${KC_ADMIN_PASSWORD}"

docker compose -f "${COMPOSE_FILE}" exec -T keycloak \
    /opt/keycloak/bin/kcadm.sh update realms/master -s sslRequired=NONE

echo "==> Obtaining admin token..."
TOKEN=$(curl -sf -X POST "${KC_URL}/realms/master/protocol/openid-connect/token" \
    -d "client_id=admin-cli" \
    -d "username=${KC_ADMIN}" \
    -d "password=${KC_ADMIN_PASSWORD}" \
    -d "grant_type=password" | python3 -c "import sys,json; print(json.load(sys.stdin)['access_token'])")

AUTH="Authorization: Bearer ${TOKEN}"

echo "==> Creating realm '${REALM}'..."
curl -sf -o /dev/null -X POST "${KC_URL}/admin/realms" \
    -H "${AUTH}" \
    -H "Content-Type: application/json" \
    -d '{
        "realm": "'"${REALM}"'",
        "enabled": true,
        "registrationAllowed": false,
        "loginWithEmailAllowed": false,
        "sslRequired": "NONE"
    }' || echo "    (realm may already exist)"

echo "==> Creating client 'portal-app'..."
curl -sf -o /dev/null -X POST "${KC_URL}/admin/realms/${REALM}/clients" \
    -H "${AUTH}" \
    -H "Content-Type: application/json" \
    -d '{
        "clientId": "portal-app",
        "enabled": true,
        "publicClient": true,
        "directAccessGrantsEnabled": false,
        "standardFlowEnabled": true,
        "redirectUris": ["http://localhost:3000/*", "http://localhost:8080/*"],
        "webOrigins": ["*"]
    }' || echo "    (client may already exist)"

echo "==> Creating authentication flow 'telegram-browser'..."
curl -sf -o /dev/null -X POST "${KC_URL}/admin/realms/${REALM}/authentication/flows" \
    -H "${AUTH}" \
    -H "Content-Type: application/json" \
    -d '{
        "alias": "telegram-browser",
        "description": "Browser flow with Telegram authentication",
        "providerId": "basic-flow",
        "topLevel": true,
        "builtIn": false
    }' || echo "    (flow may already exist)"

echo "==> Adding Telegram authenticator execution..."
curl -sf -o /dev/null -X POST "${KC_URL}/admin/realms/${REALM}/authentication/flows/telegram-browser/executions/execution" \
    -H "${AUTH}" \
    -H "Content-Type: application/json" \
    -d '{
        "provider": "telegram-authenticator"
    }' || echo "    (execution may already exist)"

echo "==> Setting execution to REQUIRED and adding config..."
EXEC_ID=$(curl -sf "${KC_URL}/admin/realms/${REALM}/authentication/flows/telegram-browser/executions" \
    -H "${AUTH}" | python3 -c "
import sys, json
execs = json.load(sys.stdin)
for e in execs:
    if e.get('providerId') == 'telegram-authenticator':
        print(e['id'])
        break
")

if [ -n "${EXEC_ID}" ]; then
    FULL_EXEC=$(curl -sf "${KC_URL}/admin/realms/${REALM}/authentication/flows/telegram-browser/executions" \
        -H "${AUTH}" | python3 -c "
import sys, json
execs = json.load(sys.stdin)
for e in execs:
    if e.get('providerId') == 'telegram-authenticator':
        e['requirement'] = 'REQUIRED'
        print(json.dumps(e))
        break
")
    curl -sf -o /dev/null -X PUT "${KC_URL}/admin/realms/${REALM}/authentication/flows/telegram-browser/executions" \
        -H "${AUTH}" \
        -H "Content-Type: application/json" \
        -d "${FULL_EXEC}"

    echo "==> Creating authenticator config..."
    curl -sf -o /dev/null -X POST "${KC_URL}/admin/realms/${REALM}/authentication/executions/${EXEC_ID}/config" \
        -H "${AUTH}" \
        -H "Content-Type: application/json" \
        -d '{
            "alias": "telegram-config",
            "config": {
                "authServiceUrl": "http://telegram-auth-service:8000",
                "authServiceExternalUrl": "http://localhost:8001",
                "botUsername": "dnid_test_bot"
            }
        }' || echo "    (config may already exist)"
fi

echo "==> Binding flow to browser..."
curl -sf -o /dev/null -X PUT "${KC_URL}/admin/realms/${REALM}" \
    -H "${AUTH}" \
    -H "Content-Type: application/json" \
    -d '{
        "browserFlow": "telegram-browser"
    }'

echo ""
echo "========================================="
echo " Keycloak setup complete!"
echo " Admin console: ${KC_URL}/admin"
echo " Realm:         ${REALM}"
echo " Auth test:     ${KC_URL}/realms/${REALM}/account"
echo "========================================="
