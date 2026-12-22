package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.applyIfNotNull
import com.faire.core.env.ConfigVars
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.writemode.WriteMode
import io.jsonwebtoken.Jwts
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.Date
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

private const val SALES_CHANNEL_SECRET = "shopify_sales_channel_secret_key"

/**
 * The plumbing every impersonation integration suite needs: reaching a probe route over Jetty with an impersonation
 * bearer token, minting such a token, and putting a brand behind an installed sales channel app.
 */
@Singleton
internal class ShopifyImpersonationTestHelper @Inject constructor(
    private val jettyService: JettyService,
    private val signingKeys: ImpersonationSigningKeys,
    private val testSetupHelper: TestSetupHelper,
    private val shopifyAppLinker: ShopifyAppLinker,
    private val configVars: ConfigVars,
    private val secretConfigVars: FakeSecretConfigVars,
    private val shopifyApiKeyProvider: ShopifyApiKeyProvider,
) {
    /** Pins the sales channel app's audience and signing secret to the values the suites sign their probes against. */
    fun configureSalesChannelKeys() {
        val salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        configVars.overrideConfigValue(salesChannelAppApiKeys.publicKey, SALES_CHANNEL_AUDIENCE)
        secretConfigVars.overrideSecret(salesChannelAppApiKeys.privateKey, SALES_CHANNEL_SECRET)
    }

    /** The Shopify app's own signing key, which must never verify an impersonation-shaped token. */
    fun salesChannelSigningKey(): SecretKey {
        val privateKey = shopifyApiKeyProvider.getSalesChannelAppApiKeys().privateKey
        val secret = secretConfigVars.getSecretOrThrow(privateKey).unsafelyDecode()
        return SecretKeySpec(secret.toByteArray(), ShopifyAppTestDefaults.HS256)
    }

    fun get(path: String, jwtToken: String?): Response {
        return execute(path, jwtToken) { it.get() }
    }

    fun post(path: String, jwtToken: String?): Response {
        return execute(path, jwtToken) { it.post("".toRequestBody()) }
    }

    fun signImpersonationClaims(
        dest: String,
        sub: String,
        sid: String,
        jti: String,
        issuedAt: Date,
        writeMode: WriteMode,
        aud: String = SALES_CHANNEL_AUDIENCE,
        posLinkId: String? = null,
        key: SecretKey = signingKeys.current,
    ): String {
        val claims = ImpersonationClaims.create(
            dest = dest,
            sub = sub,
            aud = aud,
            sid = sid,
            jti = jti,
            issuedAt = issuedAt,
            writeMode = writeMode,
            posLinkId = posLinkId,
        )
        return Jwts.builder()
            .claims()
            .add(claims.toPayload())
            .and()
            .signWith(key, signingKeys.algorithm)
            .compact()
    }

    fun linkBrandToShopify(brandToken: Token<BRAND>, shopifyStoreId: String = DEFAULT_TEST_SHOP_ID) {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandToken = brandToken, shopifyStoreId = shopifyStoreId)
    }

    private fun execute(
        path: String,
        jwtToken: String?,
        applyMethod: (Request.Builder) -> Request.Builder,
    ): Response {
        val request = applyMethod(Request.Builder())
            .url(jettyService.httpServerUrl.newBuilder().encodedPath(path).build())
            .applyIfNotNull(jwtToken) { header("Authorization", "Bearer $it") }
            .build()
        return OkHttpClient().newCall(request).execute()
    }

    internal companion object {
        const val SALES_CHANNEL_AUDIENCE = "shopify_sales_channel_public_key"
    }
}
