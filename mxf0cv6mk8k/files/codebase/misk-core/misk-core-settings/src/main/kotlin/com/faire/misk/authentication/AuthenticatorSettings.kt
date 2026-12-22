package com.faire.misk.authentication

import com.faire.core.logging.proto.ProductArea.AUTH
import com.faire.core.logging.proto.ProductArea.BOT_DEFENSE
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.SettingsFrameworkMetadata.AllowedOverrideEnvironments
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object AuthenticatorSettings : ObjectSettingsCollectionDefinition(BOT_DEFENSE) {
    val ENABLE_AUTHENTICATOR_RATE_LIMITING: ServiceSetting<Boolean> by serviceConfiguration(
        docs = """
        Enable blocking of requests after a certain number of auth failures as designated by the RateLimiter
        """.trimIndent(),
        defaultValue = true,
        productArea = BOT_DEFENSE,
        allowedOverrideEnvironments = AllowedOverrideEnvironments.NONE,
    )

    val SSO_IDENTITY_FROM_OKTA_TOKEN: ServiceSetting<Boolean> by serviceConfiguration(
        docs = """
        When true, SsoUserAuthenticator takes the caller's user from the Okta ID token that oauth2-proxy forwards
        in the Authorization header, as long as the token is valid and every audience is in
        OKTA_SSO_ACCEPTED_CLIENT_IDS. Requests without such a token keep using the X-Forwarded-Email and
        X-Forwarded-User headers.

        Set this to false for a service to revert it to header-only identity without a deploy. Services that
        install SsoAuthModule without the settings framework (e.g. backfila) always use the default value.
        """.trimIndent(),
        defaultValue = true,
        productArea = AUTH,
    )
}
