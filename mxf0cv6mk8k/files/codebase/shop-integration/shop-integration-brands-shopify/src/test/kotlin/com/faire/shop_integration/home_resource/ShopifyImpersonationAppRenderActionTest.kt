package com.faire.shop_integration.home_resource

import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.env.BackendConfigKey.SHOPIFY_SALES_CHANNEL_PUBLIC_KEY
import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeConfigVars
import com.faire.core.env.FakeEnv
import com.faire.core.logging.Redacted
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.Clock
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.secret_config_vars.ShopIntegrationImpersonationSecretConfigKey
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationClaims
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationSigningKeys
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationTokenVerifier
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.writemode.WriteMode
import com.google.gson.Gson
import com.google.inject.Guice
import io.jsonwebtoken.Jwts
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.util.Date
import javax.crypto.SecretKey
import kotlin.reflect.full.findAnnotation

private const val CURRENT_KEY = "current-impersonation-signing-key-32b"
private const val ISSUED_AT_MILLIS = 1_700_000_000_000L
private const val AUDIENCE = "shopify-app-client-id"
private const val SESSION_ID = "session-id"
private const val JWT_ID = "jwt-id"

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class ShopifyImpersonationAppRenderActionTest {
    private val settings = FakeSettings.create(definitions = setOf(ShopIntegrationSetting))
    private val clock = TestClock()
    private val secretConfigVars = FakeSecretConfigVars()
    private val configVars = FakeConfigVars()
    private val env = FakeEnv()
    private val templateBuilder = RecordingTemplateBuilder()
    private val storeId = ShopifyStoreId.fromMerchantId("impersonated-store")
    private lateinit var signingKeys: ImpersonationSigningKeys
    private lateinit var verifier: ShopifyImpersonationTokenVerifier
    private lateinit var dest: String
    private lateinit var sub: String
    private lateinit var action: ShopifyImpersonationAppRenderAction

    @BeforeEach
    fun setUp() {
        dest = Token.generate<BRAND>().id
        sub = Token.generate<USER>().id
        secretConfigVars.overrideSecret(
            ShopIntegrationImpersonationSecretConfigKey.SHOPIFY_IMPERSONATION_SIGNING_KEY,
            "[\"$CURRENT_KEY\"]",
        )
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, true)
        configVars.overrideConfigValue(SHOPIFY_SALES_CHANNEL_PUBLIC_KEY, AUDIENCE)
        clock.setNow((ISSUED_AT_MILLIS + 30_000L).toDateTime())
        val injector = Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    bind<SecretConfigVars>().toInstance(secretConfigVars)
                    bind<Gson>().toInstance(Gson())
                    bind<Settings>().toInstance(settings)
                    bind<Clock>().toInstance(clock)
                    bind<ConfigVars>().toInstance(configVars)
                }
            },
        )
        signingKeys = injector.getInstance(ImpersonationSigningKeys::class.java)
        verifier = injector.getInstance(ShopifyImpersonationTokenVerifier::class.java)
        action = ShopifyImpersonationAppRenderAction(
            settings = settings,
            tokenVerifier = verifier,
            templateBuilder = templateBuilder,
            env = env,
            storeIdResolver = ShopifyImpersonationStoreIdResolver { _, _ -> storeId },
        )
    }

    @Test
    fun `expired bootstrap token returns 403 and no html token body`() {
        val token = sign(validClaims())
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())

        assertThatThrownBy { action.handle(token) }.isForbidden()
        assertThat(templateBuilder.builtTemplate).isNull()
    }

    @Test
    fun `kill-switch off returns 403 before the token is verified`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)
        val token = sign(validClaims())

        assertThatThrownBy { action.handle(token) }.isForbidden()
        assertThat(templateBuilder.builtTemplate).isNull()
    }

    @Test
    fun `valid bootstrap token returns html with impersonation globals and no-store headers`() {
        val token = sign(validClaims())

        val response = action.handle(token)

        assertThat(response.statusCode).isEqualTo(HttpURLConnection.HTTP_OK)
        val template = response.body as ShopifySalesChannelAppHomeTemplate
        with(template) {
            assertThat(impersonation).isTrue()
            assertThat(impersonationWriteMode).isEqualTo(WriteMode.WRITE_MODE_RO.name)
            assertThat(impersonationToken).isEqualTo(token)
            assertThat(shopifyStoreId).isEqualTo(storeId.merchantId)
        }
        with(response.headers) {
            assertThat(this["Cache-Control"]).isEqualTo("no-store, private")
            assertThat(this["Referrer-Policy"]).isEqualTo("no-referrer")
            assertThat(this["X-Content-Type-Options"]).isEqualTo("nosniff")
            assertThat(this["Content-Security-Policy"]).isEqualTo(
                FrameAncestorsHeaderBuilder.build(
                    shopUrl = storeId.shopUrl,
                    branch = FrameAncestorsBranch.IMPERSONATION,
                    env = env,
                ),
            )
            assertThat(this["Content-Security-Policy"]).doesNotContain("sandbox")
        }
    }

    @Test
    fun `wrongly signed bootstrap token returns 403 and no html token body`() {
        val token = sign(validClaims(), Jwts.SIG.HS256.key().build())

        assertThatThrownBy { action.handle(token) }.isForbidden()
        assertThat(templateBuilder.builtTemplate).isNull()
    }

    @Test
    fun `missing bootstrap token returns 403 rather than an unauthenticated shell`() {
        assertThatThrownBy { action.handle(null) }.isForbidden()
        assertThat(templateBuilder.builtTemplate).isNull()
    }

    @Test
    fun `bootstrap token query param is marked Redacted so it is stripped from access logs`() {
        val bootstrapTokenParam = ShopifyImpersonationAppRenderAction::handle.parameters
            .single { it.name == "bootstrapToken" }

        assertThat(bootstrapTokenParam.findAnnotation<Redacted>()).isNotNull()
    }

    private fun validClaims(): ImpersonationClaims {
        return ImpersonationClaims.create(
            dest = dest,
            sub = sub,
            aud = AUDIENCE,
            sid = SESSION_ID,
            jti = JWT_ID,
            issuedAt = Date(ISSUED_AT_MILLIS),
            writeMode = WriteMode.WRITE_MODE_RO,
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

    private class RecordingTemplateBuilder : ShopifyAppHomeTemplate.Builder<ShopifySalesChannelAppHomeTemplate> {
        var builtTemplate: ShopifySalesChannelAppHomeTemplate? = null

        override fun build(
            localeKey: LocaleKey,
            storeId: ShopifyStoreId,
            impersonation: Boolean,
            impersonationWriteMode: String?,
            impersonationToken: String?,
        ): ShopifySalesChannelAppHomeTemplate {
            val template = ShopifySalesChannelAppHomeTemplate(
                cdnUrl = "https://cdn.example.com/",
                jsVersion = "test-version",
                vendorBundleUrl = null,
                envName = "test",
                appPublicKey = "test-public-key",
                settingsValues = "{}",
                settingsMemento = "test-memento",
                localeKey = localeKey.toProto(),
                appInstallationStatus = null,
                shopifyStoreId = storeId.merchantId,
                impersonation = impersonation,
                impersonationWriteMode = impersonationWriteMode,
                impersonationToken = impersonationToken,
            )
            builtTemplate = template
            return template
        }
    }
}
