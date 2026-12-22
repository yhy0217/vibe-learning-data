package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.API_OAUTH_GRANT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ExternalApiAuthType
import com.faire.core.session.ExternalApiAuthentication
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_MCP)
internal class ExternalApiChangeActorResolverTest {
    private val consentingUserToken = Token.generate<USER>()
    private val impersonatorUserToken = Token.generate<USER>()

    @Test
    fun `an OAuth 2_1 grant acts as the user who approved it`() {
        val authentication = authentication(type = ExternalApiAuthType.OAUTH_2_1, impersonatorUserToken = null)

        assertThat(ExternalApiChangeActorResolver.actingUserToken(authentication)).isEqualTo(consentingUserToken)
    }

    @Test
    fun `an OAuth 2_1 grant approved while impersonating acts as the impersonating employee`() {
        val authentication = authentication(
            type = ExternalApiAuthType.OAUTH_2_1,
            impersonatorUserToken = impersonatorUserToken,
        )

        assertThat(ExternalApiChangeActorResolver.actingUserToken(authentication)).isEqualTo(impersonatorUserToken)
    }

    @Test
    fun `legacy tokens and OAuth 2_0 apps keep acting as the brand`() {
        for (type in listOf(ExternalApiAuthType.LEGACY_TOKEN, ExternalApiAuthType.OAUTH_2_0)) {
            val authentication = authentication(type = type, impersonatorUserToken = null)

            assertThat(ExternalApiChangeActorResolver.actingUserToken(authentication)).isNull()
        }
    }

    @Test
    fun `an OAuth 2_1 grant records its changes as Brand MCP changes`() {
        val authentication = authentication(type = ExternalApiAuthType.OAUTH_2_1, impersonatorUserToken = null)

        assertThat(ExternalApiChangeActorResolver.changeSource(authentication, Product.CreatedWith.EXTERNAL_API_V2))
            .isEqualTo(Product.CreatedWith.BRAND_MCP)
    }

    @Test
    fun `legacy tokens and OAuth 2_0 apps keep the requested change source`() {
        for (type in listOf(ExternalApiAuthType.LEGACY_TOKEN, ExternalApiAuthType.OAUTH_2_0)) {
            val authentication = authentication(type = type, impersonatorUserToken = null)

            assertThat(ExternalApiChangeActorResolver.changeSource(authentication, Product.CreatedWith.EXTERNAL_API_V2))
                .isEqualTo(Product.CreatedWith.EXTERNAL_API_V2)
        }
    }

    private fun authentication(
        type: ExternalApiAuthType,
        impersonatorUserToken: Token<USER>?,
    ): ExternalApiAuthentication {
        return ExternalApiAuthentication(
            type = type,
            oauthClientId = "https://claude.ai/oauth/mcp-oauth-client-metadata",
            oauthGrantToken = Token.generate<API_OAUTH_GRANT>(),
            userToken = consentingUserToken,
            impersonatorUserToken = impersonatorUserToken,
        )
    }
}
