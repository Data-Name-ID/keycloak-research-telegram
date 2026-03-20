package com.kts.keycloak.telegram;

import org.keycloak.Config;
import org.keycloak.authentication.Authenticator;
import org.keycloak.authentication.AuthenticatorFactory;
import org.keycloak.models.AuthenticationExecutionModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.provider.ProviderConfigProperty;

import java.util.List;

public class TelegramAuthenticatorFactory implements AuthenticatorFactory {

    public static final String PROVIDER_ID = "telegram-authenticator";
    private static final TelegramAuthenticator SINGLETON = new TelegramAuthenticator();

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getDisplayType() {
        return "Telegram Authentication";
    }

    @Override
    public String getHelpText() {
        return "Authenticates users via Telegram bot with phone number verification";
    }

    @Override
    public String getReferenceCategory() {
        return "telegram";
    }

    @Override
    public boolean isConfigurable() {
        return true;
    }

    @Override
    public AuthenticationExecutionModel.Requirement[] getRequirementChoices() {
        return new AuthenticationExecutionModel.Requirement[]{
                AuthenticationExecutionModel.Requirement.REQUIRED,
                AuthenticationExecutionModel.Requirement.ALTERNATIVE,
                AuthenticationExecutionModel.Requirement.DISABLED
        };
    }

    @Override
    public boolean isUserSetupAllowed() {
        return false;
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        ProviderConfigProperty authServiceUrl = new ProviderConfigProperty();
        authServiceUrl.setName("authServiceUrl");
        authServiceUrl.setLabel("Auth Service URL (Internal)");
        authServiceUrl.setHelpText("Internal Docker-network URL of the Telegram auth service");
        authServiceUrl.setType(ProviderConfigProperty.STRING_TYPE);
        authServiceUrl.setDefaultValue("http://telegram-auth-service:8000");

        ProviderConfigProperty authServiceExternalUrl = new ProviderConfigProperty();
        authServiceExternalUrl.setName("authServiceExternalUrl");
        authServiceExternalUrl.setLabel("Auth Service URL (External)");
        authServiceExternalUrl.setHelpText("Browser-accessible URL of the Telegram auth service");
        authServiceExternalUrl.setType(ProviderConfigProperty.STRING_TYPE);
        authServiceExternalUrl.setDefaultValue("http://localhost:8001");

        ProviderConfigProperty botUsername = new ProviderConfigProperty();
        botUsername.setName("botUsername");
        botUsername.setLabel("Telegram Bot Username");
        botUsername.setHelpText("Username of the Telegram bot (without @)");
        botUsername.setType(ProviderConfigProperty.STRING_TYPE);
        botUsername.setDefaultValue("dnid_test_bot");

        return List.of(authServiceUrl, authServiceExternalUrl, botUsername);
    }

    @Override
    public Authenticator create(KeycloakSession session) {
        return SINGLETON;
    }

    @Override
    public void init(Config.Scope config) {
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
    }

    @Override
    public void close() {
    }
}
