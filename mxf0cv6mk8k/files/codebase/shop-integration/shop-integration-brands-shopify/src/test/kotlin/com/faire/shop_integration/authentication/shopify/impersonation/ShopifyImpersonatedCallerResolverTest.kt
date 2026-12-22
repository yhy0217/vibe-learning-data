package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.env.BackendConfigKey.SHOPIFY_SALES_CHANNEL_PUBLIC_KEY
import com.faire.core.env.FakeConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.secret_config_vars.ShopIntegrationImpersonationSecretConfigKey
import com.faire.settings.FakeSettings
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.shop_integration.home_resource.ShopifyImpersonationStoreIdResolver
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.writemode.WriteMode
import com.google.gson.Gson
import io.jsonwebtoken.Jwts
import misk.exceptions.UnauthenticatedException
import misk.scope.ActionScoped
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Date
import javax.crypto.SecretKey

private const val CURRENT_KEY = "current-impersonation-signing-key-32b"
private const val ISSUED_AT_MILLIS = 1_700_000_000_000L
private const val AUDIENCE = "shopify-app-client-id"
private const val SESSION_ID = "session-id"
private const val JWT_ID = "jwt-id"
private const val MERCHANT_ID = "impersonated-store"
private const val PINNED_POS_LINK_ID = "pinned-pos-link-id"

private data class ResolveCall(val brandToken: Token<BRAND>, val posLinkId: String?)

/**
 * Unit coverage for the inline authentication that `ShopifySalesChannelGraphQLAction.salesChannelGraphQL` performs. The token
 * shapes themselves belong to [ShopifyImpersonationTokenVerifierTest] and the destination rules to
 * `ShopifyImpersonationStoreIdResolverTest`; what is pinned here is how this resolver composes them into
 * "not an impersonation request" (null) versus "an impersonation request that may not proceed" (throw).
 */
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonatedCallerResolverTest {
    private val settings = FakeSettings.create(definitions = setOf(ShopIntegrationSetting))
    private val clock = TestClock()
    private val secretConfigVars = FakeSecretConfigVars()
    private val configVars = FakeConfigVars()
    private val resolveCalls = mutableListOf<ResolveCall>()

    private var httpCall: HttpCall = callWithoutAuthorization()
    private var storeIdFor: (ResolveCall) -> ShopifyStoreId? = { ShopifyStoreId.fromMerchantId(MERCHANT_ID) }

    private lateinit var signingKeys: ImpersonationSigningKeys
    private lateinit var resolver: ShopifyImpersonatedCallerResolver
    private lateinit var brandToken: Token<BRAND>
    private lateinit var actorToken: Token<USER>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        actorToken = Token.generate()
        secretConfigVars.overrideSecret(
            ShopIntegrationImpersonationSecretConfigKey.SHOPIFY_IMPERSONATION_SIGNING_KEY,
            "[\"$CURRENT_KEY\"]",
        )
        signingKeys = ImpersonationSigningKeys(secretConfigVars, Gson())
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, true)
        configVars.overrideConfigValue(SHOPIFY_SALES_CHANNEL_PUBLIC_KEY, AUDIENCE)
        clock.setNow((ISSUED_AT_MILLIS + 30_000L).toDateTime())
        resolver = ShopifyImpersonatedCallerResolver(
            httpCall = object : ActionScoped<HttpCall> {
                override fun get(): HttpCall = httpCall
            },
            settings = settings,
            tokenVerifier = ShopifyImpersonationTokenVerifier(
                settings = settings,
                signingKeys = signingKeys,
                clock = clock,
                configVars = configVars,
            ),
            storeIdResolver = ShopifyImpersonationStoreIdResolver { brand, posLinkId ->
                ResolveCall(brand, posLinkId).let {
                    resolveCalls += it
                    storeIdFor(it)
                }
            },
        )
    }

    @Test
    fun `returns null when the request carries no authorization header`() {
        assertThat(resolver.resolve()).isNull()
        assertThat(resolveCalls).isEmpty()
    }

    @Test
    fun `returns null when the kill-switch is off`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)
        presentToken(sign(validClaims()))

        assertThat(resolver.resolve()).isNull()
        assertThat(resolveCalls).isEmpty()
    }

    @Test
    fun `returns null when the presented token has expired`() {
        presentToken(sign(validClaims()))
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())

        assertThat(resolver.resolve()).isNull()
        assertThat(resolveCalls).isEmpty()
    }

    @Test
    fun `returns null when the presented token is signed with an unrelated key`() {
        presentToken(sign(validClaims(), Jwts.SIG.HS256.key().build()))

        assertThat(resolver.resolve()).isNull()
        assertThat(resolveCalls).isEmpty()
    }

    @Test
    fun `returns null when the authorization header carries something that is not a token`() {
        presentToken("not-a-jwt")

        assertThat(resolver.resolve()).isNull()
        assertThat(resolveCalls).isEmpty()
    }

    @Test
    fun `throws when a verified token names a destination that does not resolve`() {
        storeIdFor = { null }
        presentToken(sign(validClaims()))

        assertThatThrownBy { resolver.resolve() }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Impersonation token destination is not impersonable")
    }

    @Test
    fun `returns the destination brand and store for a verified token`() {
        presentToken(sign(validClaims()))

        assertThat(resolver.resolve()).isEqualTo(
            ShopifyImpersonatedCaller(
                brandToken = brandToken,
                shopifyStoreId = ShopifyStoreId.fromMerchantId(MERCHANT_ID),
            ),
        )
    }

    @Test
    fun `asks the store id resolver for the brand and the pos link the token pins`() {
        presentToken(sign(validClaims(posLinkId = PINNED_POS_LINK_ID)))

        resolver.resolve()

        assertThat(resolveCalls).containsExactly(ResolveCall(brandToken, PINNED_POS_LINK_ID))
    }

    @Test
    fun `asks the store id resolver for the brand alone when the token pins no pos link`() {
        presentToken(sign(validClaims()))

        resolver.resolve()

        assertThat(resolveCalls).containsExactly(ResolveCall(brandToken, null))
    }

    private fun presentToken(token: String) {
        httpCall = FakeHttpCall(
            requestHeaders = Headers.Builder().add("Authorization", "Bearer $token").build(),
        )
    }

    private fun callWithoutAuthorization(): FakeHttpCall {
        return FakeHttpCall(requestHeaders = Headers.Builder().build())
    }

    private fun validClaims(posLinkId: String? = null): ImpersonationClaims {
        return ImpersonationClaims.create(
            dest = brandToken.id,
            sub = actorToken.id,
            aud = AUDIENCE,
            sid = SESSION_ID,
            jti = JWT_ID,
            issuedAt = Date(ISSUED_AT_MILLIS),
            writeMode = WriteMode.WRITE_MODE_RO,
            posLinkId = posLinkId,
        )
    }

    private fun sign(claims: ImpersonationClaims, key: SecretKey = signingKeys.current): String {
        return Jwts.builder()
            .claims()
            .add(claims.toPayload())
            .and()
            .signWith(key, signingKeys.algorithm)
            .compact()
    }
}
