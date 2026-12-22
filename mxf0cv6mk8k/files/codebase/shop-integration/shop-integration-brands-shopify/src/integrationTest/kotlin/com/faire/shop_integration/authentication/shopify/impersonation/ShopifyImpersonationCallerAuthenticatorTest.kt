package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.capabilities.TestCapabilitiesModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.kafka.BackendTestKafkaFirehoseModule
import com.faire.kafka.KafkaEventSettings.KAFKA_FIREHOSE_STREAMS
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationTestHelper.Companion.SALES_CHANNEL_AUDIENCE
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.shop_integration.web.NonMutatingForShopifyImpersonation
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.clients.shopify.ShopifySalesChannelJwtTestHelper
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.Authenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.MDC
import java.time.Clock
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import misk.web.Response as MiskResponse

private const val AUTH_PROBE_PATH = "/impersonation-auth-probe"
private const val AUTH_PROBE_WRITE_PATH = "/impersonation-auth-probe-write"
private const val AUTH_PROBE_EXEMPT_WRITE_PATH = "/impersonation-auth-probe-exempt-write"
private const val AUTH_PROBE_SCOPED_PATH = "/impersonation-auth-probe-scoped"
private const val SECOND_TEST_SHOP_ID = "shopify-second-test-store"
private const val OTHER_AUDIENCE = "other-app-client-id"
private const val SESSION_ID = "impersonation-session-id"
private const val JWT_ID = "impersonation-jwt-id"
private const val TRUNCATED_BEARER = "eyJhbGciOiJIUzI1NiJ9.e30"
private const val SHOPIFY_IMPERSONATION = "shopify_impersonation"
private const val SHOPIFY_IMPERSONATION_ACTOR = "shopify_impersonation_actor"
private const val SHOPIFY_IMPERSONATION_SID = "shopify_impersonation_sid"
private const val SHOPIFY_IMPERSONATION_WRITE_MODE = "shopify_impersonation_write_mode"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationCallerAuthenticatorTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
            install(BrandsShopifyAuthenticationModule())
            install(FaireAuthModule())
            install(TestCapabilitiesModule)
            install(BackendTestKafkaFirehoseModule)
            install(WebActionModule.create<AuthProbeAction>())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var helper: ShopifyImpersonationTestHelper

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var shopifySalesChannelJwtTestHelper: ShopifySalesChannelJwtTestHelper

    @Inject
    private lateinit var signingKeys: ImpersonationSigningKeys

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var scopeRecorder: BrandScopeRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var issuedAtTime: Date
    private lateinit var notBeforeTime: Date
    private lateinit var expirationTime: Date
    private lateinit var dest: String
    private lateinit var sub: String

    @BeforeEach
    fun setup() {
        dest = Token.generate<BRAND>().id
        sub = Token.generate<USER>().id
        helper.configureSalesChannelKeys()
        settingsMutator.writeSingleValue(KAFKA_FIREHOSE_STREAMS, listOf("proto_shopify_impersonation_events"))
        val now = DateTime(Clock.systemUTC().millis())
        clock.setNow(now)
        issuedAtTime = Date(clock.currentTimeMillis())
        notBeforeTime = Date(clock.currentTimeMillis())
        expirationTime = Date(clock.currentDateTime().plusMinutes(1).millis)
    }

    @Test
    fun `impersonation-signed token authenticates only through the impersonation branch`() {
        linkBrandToShopify(dest.toToken<BRAND>())
        val token = signImpersonationClaims(signingKeys.current)

        val response = get(token)

        assertThat(response.code).isEqualTo(200)
        val body = parseProbe(response.body.string())
        with(body) {
            assertThat(service).isEqualTo("shopify-sales-channel")
            assertThat(user).isNull()
            assertThat(rawTokenPresent).isFalse()
            assertThat(impersonationPresent).isTrue()
            assertThat(impersonationSid).isEqualTo(SESSION_ID)
            assertThat(impersonationActor).isEqualTo(sub)
            assertThat(impersonationWriteMode).isEqualTo(WriteMode.WRITE_MODE_RO.name)
            assertThat(mdcImpersonation).isEqualTo("true")
            assertThat(mdcActor).isEqualTo(sub)
            assertThat(mdcSid).isEqualTo(SESSION_ID)
            assertThat(mdcWriteMode).isEqualTo(WriteMode.WRITE_MODE_RO.name)
        }
        assertThat(token.contains(body.service.orEmpty())).isFalse()
    }

    @Test
    fun `brand Shopify session token authenticates only through the Shopify branch`() {
        linkBrandToShopify(Token.generate())
        val token = shopifySalesChannelJwtTestHelper.salesChannelJwtGeneratorForMerchant(
            expirationTime = expirationTime,
            notBeforeTime = notBeforeTime,
            issuedAtTime = issuedAtTime,
        )

        val response = get(token)

        assertThat(response.code).isEqualTo(200)
        val body = parseProbe(response.body.string())
        with(body) {
            assertThat(service).isEqualTo("shopify-sales-channel")
            assertThat(impersonationPresent).isFalse()
            assertThat(mdcImpersonation).isNull()
            assertThat(mdcActor).isNull()
            assertThat(mdcSid).isNull()
            assertThat(mdcWriteMode).isNull()
        }
    }

    @Test
    fun `key-disjointness rejects cross-signed tokens in both directions`() {
        val impersonationShapedShopifySigned = signImpersonationClaims(helper.salesChannelSigningKey())
        val shopifyShapedImpersonationSigned = shopifySalesChannelJwtTestHelper.salesChannelJwtGeneratorForMerchant(
            secretKeySpec = SecretKeySpec(signingKeys.current.encoded, ShopifyAppTestDefaults.HS256),
            expirationTime = expirationTime,
            notBeforeTime = notBeforeTime,
            issuedAtTime = issuedAtTime,
        )

        assertThat(get(impersonationShapedShopifySigned).code).isEqualTo(403)
        assertThat(get(shopifyShapedImpersonationSigned).code).isEqualTo(403)
    }

    @Test
    fun `impersonation token minted for another audience does not authenticate`() {
        val token = signImpersonationClaims(signingKeys.current, aud = OTHER_AUDIENCE)

        assertThat(get(token).code).isEqualTo(403)
    }

    @Test
    fun `malformed or truncated bearer values authenticate through neither branch`() {
        assertThat(get(TRUNCATED_BEARER).code).isEqualTo(403)
        assertThat(get("not-a-jwt").code).isEqualTo(403)
        assertThat(get(null).code).isEqualTo(403)
    }

    @Test
    fun `read-only impersonation token is rejected on mutating actions`() {
        linkBrandToShopify(dest.toToken<BRAND>())
        val token = signImpersonationClaims(signingKeys.current)

        assertThat(post(AUTH_PROBE_WRITE_PATH, token).code).isEqualTo(403)
        assertThat(post(AUTH_PROBE_EXEMPT_WRITE_PATH, token).code).isEqualTo(200)
    }

    @Test
    fun `read-write impersonation token is allowed on mutating actions`() {
        linkBrandToShopify(dest.toToken<BRAND>())
        val token = signImpersonationClaims(signingKeys.current, writeMode = WriteMode.WRITE_MODE_RW)

        assertThat(get(token).code).isEqualTo(200)
        assertThat(post(AUTH_PROBE_WRITE_PATH, token).code).isEqualTo(200)
    }

    @Test
    fun `impersonation token scopes Shopify sales channel actions from dest brand token`() {
        val brandToken = dest.toToken<BRAND>()
        linkBrandToShopify(brandToken)
        val token = signImpersonationClaims(signingKeys.current)

        val response = get(token, AUTH_PROBE_SCOPED_PATH)

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo(brandToken.id)
        assertThat(scopeRecorder.recordedBrandTokenIds()).containsExactly(brandToken.id)
    }

    /**
     * The destination cases no component test reaches: the `pos_link_id` claim survives to scoping, and a resolver null
     * becomes a 401 before brand scope opens. Resolution rules themselves: `ShopifyImpersonationStoreIdResolverTest`.
     */
    @Test
    fun `a token naming one of the brand's several active links scopes to that link`() {
        val brandToken = dest.toToken<BRAND>()
        linkBrandToShopify(brandToken)
        attachAdditionalStore(brandToken, shopifyStoreId = SECOND_TEST_SHOP_ID)
        val posLinkId = activePosLinkIds(brandToken).first()
        val token = signImpersonationClaims(signingKeys.current, posLinkId = posLinkId)

        val response = get(token, AUTH_PROBE_SCOPED_PATH)

        assertThat(response.code).isEqualTo(200)
        assertThat(scopeRecorder.recordedBrandTokenIds()).containsExactly(brandToken.id)
    }

    @Test
    fun `a claimless token for a brand with several active links is rejected as unauthenticated`() {
        val brandToken = dest.toToken<BRAND>()
        linkBrandToShopify(brandToken)
        attachAdditionalStore(brandToken, shopifyStoreId = SECOND_TEST_SHOP_ID)
        val token = signImpersonationClaims(signingKeys.current)

        val response = get(token, AUTH_PROBE_SCOPED_PATH)

        assertThat(response.code).isEqualTo(401)
        assertThat(scopeRecorder.recordedBrandTokenIds()).isEmpty()
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class AuthProbeAction @Inject internal constructor(
        private val miskCaller: ActionScoped<MiskCaller>,
        private val impersonationContextHolder: ActionScopedOptional<ImpersonationContextHolder>,
        private val brandLinkScoping: BrandLinkScoping,
        private val scopeRecorder: BrandScopeRecorder,
    ) : WebAction {
        @Get(AUTH_PROBE_PATH)
        @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
        @Authenticated(services = ["shopify-sales-channel"])
        fun get(): MiskResponse<String> {
            val caller = miskCaller.get()
            val context = impersonationContextHolder.getIfInScope()?.value
            val body = listOf(
                "service=${caller.service}",
                "user=${caller.user}",
                "impersonationPresent=${context != null}",
                "impersonationSid=${context?.sid}",
                "impersonationActor=${context?.actor?.id}",
                "impersonationWriteMode=${context?.writeMode?.name}",
                "mdcImpersonation=${MDC.get(SHOPIFY_IMPERSONATION)}",
                "mdcActor=${MDC.get(SHOPIFY_IMPERSONATION_ACTOR)}",
                "mdcSid=${MDC.get(SHOPIFY_IMPERSONATION_SID)}",
                "mdcWriteMode=${MDC.get(SHOPIFY_IMPERSONATION_WRITE_MODE)}",
            ).joinToString("\n")
            return MiskResponse(body, statusCode = 200)
        }

        @Post(AUTH_PROBE_WRITE_PATH)
        @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
        @Authenticated(services = ["shopify-sales-channel"])
        @ShopifySalesChannelAppScoping
        fun post(): MiskResponse<String> = MiskResponse("ok", statusCode = 200)

        @Post(AUTH_PROBE_EXEMPT_WRITE_PATH)
        @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
        @Authenticated(services = ["shopify-sales-channel"])
        @ShopifySalesChannelAppScoping
        @NonMutatingForShopifyImpersonation
        fun postExempt(): MiskResponse<String> = MiskResponse("ok", statusCode = 200)

        @Get(AUTH_PROBE_SCOPED_PATH)
        @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
        @Authenticated(services = ["shopify-sales-channel"])
        @ShopifySalesChannelAppScoping
        fun getScoped(): MiskResponse<String> {
            val scopedBrandTokenId = brandLinkScoping.faireBrandToken.id
            scopeRecorder.record(scopedBrandTokenId)
            return MiskResponse(scopedBrandTokenId, statusCode = 200)
        }
    }

    /**
     * Records one entry per action invocation that observed an open Faire brand scope, so a test can
     * assert brand scope was entered exactly once, or never entered at all.
     */
    @Singleton
    class BrandScopeRecorder @Inject constructor() {
        private val brandTokenIds = CopyOnWriteArrayList<String>()

        fun record(brandTokenId: String) {
            brandTokenIds.add(brandTokenId)
        }

        fun recordedBrandTokenIds(): List<String> = brandTokenIds.toList()
    }

    private fun get(jwtToken: String?, path: String = AUTH_PROBE_PATH): Response {
        return helper.get(path, jwtToken)
    }

    private fun post(path: String, jwtToken: String): Response {
        return helper.post(path, jwtToken)
    }

    private fun signImpersonationClaims(
        key: SecretKey,
        writeMode: WriteMode = WriteMode.WRITE_MODE_RO,
        aud: String = SALES_CHANNEL_AUDIENCE,
        posLinkId: String? = null,
    ): String {
        return helper.signImpersonationClaims(
            dest = dest,
            sub = sub,
            sid = SESSION_ID,
            jti = JWT_ID,
            issuedAt = issuedAtTime,
            writeMode = writeMode,
            aud = aud,
            posLinkId = posLinkId,
            key = key,
        )
    }

    private fun linkBrandToShopify(brandToken: Token<BRAND>, shopifyStoreId: String = DEFAULT_TEST_SHOP_ID) {
        helper.linkBrandToShopify(brandToken, shopifyStoreId)
    }

    /**
     * `BrandLinkManager` refuses a second link for an already connected brand, so an extra active link is created
     * through the factory directly. A brand can still end up holding several active links in production, which is the
     * state this covers.
     */
    private fun attachAdditionalStore(brandToken: Token<BRAND>, shopifyStoreId: String) {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                ShopifyStoreId.fromMerchantId(shopifyStoreId),
            )!!
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
        }
    }

    private fun activePosLinkIds(brandToken: Token<BRAND>): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findAllActiveByBrandToken(session, brandToken).map { it.pos_link.token.id }
        }
    }

    private fun parseProbe(body: String): ProbeResult {
        val fields = body.lineSequence()
            .map { it.substringBefore("=") to it.substringAfter("=", missingDelimiterValue = "") }
            .toMap()
        return ProbeResult(
            service = fields["service"]?.nullIfLiteralNull(),
            user = fields["user"]?.nullIfLiteralNull(),
            impersonationPresent = fields["impersonationPresent"].toBoolean(),
            impersonationSid = fields["impersonationSid"]?.nullIfLiteralNull(),
            impersonationActor = fields["impersonationActor"]?.nullIfLiteralNull(),
            impersonationWriteMode = fields["impersonationWriteMode"]?.nullIfLiteralNull(),
            mdcImpersonation = fields["mdcImpersonation"]?.nullIfLiteralNull(),
            mdcActor = fields["mdcActor"]?.nullIfLiteralNull(),
            mdcSid = fields["mdcSid"]?.nullIfLiteralNull(),
            mdcWriteMode = fields["mdcWriteMode"]?.nullIfLiteralNull(),
            rawTokenPresent = body.contains("eyJ"),
        )
    }

    private data class ProbeResult(
        val service: String?,
        val user: String?,
        val impersonationPresent: Boolean,
        val impersonationSid: String?,
        val impersonationActor: String?,
        val impersonationWriteMode: String?,
        val mdcImpersonation: String?,
        val mdcActor: String?,
        val mdcSid: String?,
        val mdcWriteMode: String?,
        val rawTokenPresent: Boolean,
    )
}

private fun String.nullIfLiteralNull(): String? {
    return takeUnless { it.isEmpty() || it == "null" }
}
