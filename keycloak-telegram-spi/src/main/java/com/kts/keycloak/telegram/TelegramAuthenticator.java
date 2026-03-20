package com.kts.keycloak.telegram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import org.keycloak.authentication.AuthenticationFlowContext;
import org.keycloak.authentication.AuthenticationFlowError;
import org.keycloak.authentication.Authenticator;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public class TelegramAuthenticator implements Authenticator {

    private static final Logger LOG = Logger.getLogger(TelegramAuthenticator.class.getName());
    private static final String SESSION_TOKEN_NOTE = "telegram_session_token";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Override
    public void authenticate(AuthenticationFlowContext context) {
        String sessionToken = UUID.randomUUID().toString();
        context.getAuthenticationSession().setAuthNote(SESSION_TOKEN_NOTE, sessionToken);

        String authServiceUrl = getConfigValue(context, "authServiceUrl",
                "http://telegram-auth-service:8000");
        String authServiceExternalUrl = getConfigValue(context, "authServiceExternalUrl",
                "http://localhost:8001");
        String botUsername = getConfigValue(context, "botUsername", "dnid_test_bot");

        try {
            String body = MAPPER.writeValueAsString(Map.of("session_token", sessionToken));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(authServiceUrl + "/api/auth/session"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .timeout(Duration.ofSeconds(5))
                    .build();
            HttpResponse<String> resp = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new RuntimeException(
                        "Auth service returned " + resp.statusCode() + ": " + resp.body());
            }
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Failed to create auth session in Telegram service", e);
            context.failureChallenge(
                    AuthenticationFlowError.INTERNAL_ERROR,
                    context.form()
                            .setError("telegramServiceUnavailable")
                            .createErrorPage(Response.Status.INTERNAL_SERVER_ERROR)
            );
            return;
        }

        String botLink = "https://t.me/" + botUsername + "?start=auth_" + sessionToken;

        Response challenge = context.form()
                .setAttribute("telegramBotLink", botLink)
                .setAttribute("sessionToken", sessionToken)
                .setAttribute("authServiceUrl", authServiceExternalUrl)
                .createForm("telegram-login.ftl");
        context.challenge(challenge);
    }

    @Override
    public void action(AuthenticationFlowContext context) {
        MultivaluedMap<String, String> formData = context.getHttpRequest().getDecodedFormParameters();
        String sessionToken = context.getAuthenticationSession().getAuthNote(SESSION_TOKEN_NOTE);

        if (sessionToken == null) {
            context.attempted();
            return;
        }

        String authServiceUrl = getConfigValue(context, "authServiceUrl",
                "http://telegram-auth-service:8000");

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(authServiceUrl + "/api/auth/status/" + sessionToken))
                    .GET()
                    .timeout(Duration.ofSeconds(5))
                    .build();
            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode json = MAPPER.readTree(response.body());
            String status = json.get("status").asText();

            if ("completed".equals(status)) {
                String telegramId = getJsonText(json, "telegram_id");
                String firstName = getJsonText(json, "first_name");
                String lastName = getJsonText(json, "last_name");
                String phoneNumber = getJsonText(json, "phone_number");
                String username = getJsonText(json, "username");

                UserModel user = findOrCreateUser(
                        context, telegramId, firstName, lastName, phoneNumber, username);
                context.setUser(user);
                context.success();
            } else if ("expired".equals(status)) {
                context.failureChallenge(
                        AuthenticationFlowError.EXPIRED_CODE,
                        context.form()
                                .setError("telegramAuthExpired")
                                .createErrorPage(Response.Status.BAD_REQUEST)
                );
            } else {
                authenticate(context);
            }
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Failed to verify Telegram auth session", e);
            context.failureChallenge(
                    AuthenticationFlowError.INTERNAL_ERROR,
                    context.form()
                            .setError("telegramServiceUnavailable")
                            .createErrorPage(Response.Status.INTERNAL_SERVER_ERROR)
            );
        }
    }

    private UserModel findOrCreateUser(AuthenticationFlowContext context,
                                       String telegramId, String firstName,
                                       String lastName, String phoneNumber,
                                       String username) {
        KeycloakSession session = context.getSession();
        RealmModel realm = context.getRealm();

        List<UserModel> users = session.users()
                .searchForUserByUserAttributeStream(realm, "telegram_id", telegramId)
                .toList();

        UserModel user;
        if (!users.isEmpty()) {
            user = users.get(0);
        } else {
            String kcUsername = "tg_" + telegramId;
            user = session.users().addUser(realm, kcUsername);
            user.setEnabled(true);
            user.setEmailVerified(false);
        }

        user.setFirstName(firstName);
        if (lastName != null && !lastName.isEmpty()) {
            user.setLastName(lastName);
        }
        user.setSingleAttribute("telegram_id", telegramId);
        user.setSingleAttribute("phone_number", phoneNumber);
        if (username != null && !username.isEmpty()) {
            user.setSingleAttribute("telegram_username", username);
        }

        return user;
    }

    private String getConfigValue(AuthenticationFlowContext context, String key, String defaultValue) {
        if (context.getAuthenticatorConfig() != null
                && context.getAuthenticatorConfig().getConfig() != null) {
            return context.getAuthenticatorConfig().getConfig().getOrDefault(key, defaultValue);
        }
        return defaultValue;
    }

    private String getJsonText(JsonNode node, String field) {
        if (node.has(field) && !node.get(field).isNull()) {
            return node.get(field).asText();
        }
        return "";
    }

    @Override
    public boolean requiresUser() {
        return false;
    }

    @Override
    public boolean configuredFor(KeycloakSession session, RealmModel realm, UserModel user) {
        return true;
    }

    @Override
    public void setRequiredActions(KeycloakSession session, RealmModel realm, UserModel user) {
    }

    @Override
    public void close() {
    }
}
