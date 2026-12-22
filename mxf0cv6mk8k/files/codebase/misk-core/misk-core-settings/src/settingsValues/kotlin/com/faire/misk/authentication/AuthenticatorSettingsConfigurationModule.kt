package com.faire.misk.authentication

import com.faire.misk.authentication.AuthenticatorSettings.ENABLE_AUTHENTICATOR_RATE_LIMITING
import com.faire.misk.authentication.AuthenticatorSettings.SSO_IDENTITY_FROM_OKTA_TOKEN
import com.faire.settings.configuration.SettingConfigurationModule

internal object AuthenticatorSettingsConfigurationModule : SettingConfigurationModule(AuthenticatorSettings) {
    override fun configureValues() {
        setting(ENABLE_AUTHENTICATOR_RATE_LIMITING) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }
        setting(SSO_IDENTITY_FROM_OKTA_TOKEN) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
