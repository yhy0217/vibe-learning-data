package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException.Companion.forbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipping.fulfillment.service.FaireAccount
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.BrandAccount
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.ParentAccount
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobAuthorizationResolver @Inject constructor(
    private val fulfillmentAuthenticationService: FulfillmentAuthenticationService,
    private val secretConfigVars: SecretConfigVars,
) {
    fun forBrand(brandToken: Token<BRAND>): String {
        val accessToken = fulfillmentAuthenticationService.getAccessToken(brandToken, FulfillmentVendor.SHIPBOB)
            ?: throw forbidden("No access token available for ShipBob fulfillment vendor")

        return "Bearer ${accessToken.value}"
    }

    fun forParentAccount(): String {
        val patToken = secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.SHIPBOB_PAT_TOKEN)
        return "Bearer ${patToken.unsafelyDecode()}"
    }

    fun forCredentialContext(credentialContext: FulfillmentCredentialContext): String =
        when (credentialContext) {
            is BrandAccount -> forBrand(credentialContext.brandToken)
            is ParentAccount -> {
                requireSupportedParentAccount(credentialContext.account)
                forParentAccount()
            }
        }

    fun requireSupportedParentAccount(account: FaireAccount) {
        require(account == FaireAccount.SHIPBOB) {
            "Unsupported parent fulfillment account: $account"
        }
    }
}
