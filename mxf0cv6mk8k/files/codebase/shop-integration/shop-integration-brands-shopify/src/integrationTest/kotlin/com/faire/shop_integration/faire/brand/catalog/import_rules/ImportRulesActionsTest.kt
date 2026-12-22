package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.capabilities.TestCapabilitiesModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.shop_integration.FieldImportRules
import com.faire.shop_integration.GetImportRulesResponse
import com.faire.shop_integration.ImportRules
import com.faire.shop_integration.SaveImportRulesRequest
import com.faire.shop_integration.SaveImportRulesResponse
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.clients.shopify.ShopifySalesChannelJwtTestHelper
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.util.Date
import com.faire.shop_integration.ImportRule as ImportRuleProto
import com.faire.shop_integration.ImportRuleConditionType as ImportRuleConditionTypeProto
import com.faire.shop_integration.ImportRuleField as ImportRuleFieldProto

private const val IMPORT_RULES_PATH = "$SHOPIFY_SALES_CHANNEL_PATH/import-rules"
private const val TAG_VALUE = "wholesale"
private const val FIELD_VALUE = "6"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class ImportRulesActionsTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
            install(BrandsShopifyAuthenticationModule())
            install(FaireAuthModule())
            install(TestCapabilitiesModule)
        }
    }

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var shopifySalesChannelJwtTestHelper: ShopifySalesChannelJwtTestHelper

    @Inject
    private lateinit var shopifyApiKeyProvider: ShopifyApiKeyProvider

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var gson: Gson

    private val brandToken: Token<BRAND> = Token.generate()
    private val httpClient = OkHttpClient()

    @BeforeEach
    fun setUp() {
        val salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        configVars.overrideConfigValue(salesChannelAppApiKeys.publicKey, "shopify_sales_channel_public_key")
        secretConfigVars.overrideSecret(salesChannelAppApiKeys.privateKey, "shopify_sales_channel_secret_key")
        clock.setNow(DateTime(Clock.systemUTC().millis()))

        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandToken = brandToken, shopifyStoreId = DEFAULT_TEST_SHOP_ID)
    }

    @Test
    fun `get returns a default rule for every supported field`() {
        val collection = get<GetImportRulesResponse>(IMPORT_RULES_PATH).importRules!!

        assertThat(collection.rules).containsExactly(
            FieldImportRules(
                field_ = ImportRuleFieldProto.MIN_ORDER_QUANTITY,
                rules = listOf(ImportRuleProto(conditionType = ImportRuleConditionTypeProto.DEFAULT)),
            ),
            FieldImportRules(
                field_ = ImportRuleFieldProto.CASE_PACK_SIZE,
                rules = listOf(ImportRuleProto(conditionType = ImportRuleConditionTypeProto.DEFAULT)),
            ),
        )
    }

    @Test
    fun `save stores the rules and returns them with tokens`() {
        val tagRule = ImportRuleProto(
            conditionType = ImportRuleConditionTypeProto.TAG,
            conditionValue = TAG_VALUE,
            fieldValue = FIELD_VALUE,
        )
        val collection = ImportRules(
            rules = listOf(
                FieldImportRules(
                    field_ = ImportRuleFieldProto.MIN_ORDER_QUANTITY,
                    rules = listOf(ImportRuleProto(conditionType = ImportRuleConditionTypeProto.DEFAULT), tagRule),
                ),
            ),
        )

        val saved = post<SaveImportRulesRequest, SaveImportRulesResponse>(
            path = IMPORT_RULES_PATH,
            body = SaveImportRulesRequest(importRules = collection),
        ).importRules!!

        val savedRules = saved.rules.single { it.field_ == ImportRuleFieldProto.MIN_ORDER_QUANTITY }.rules
        assertThat(savedRules).allSatisfy { assertThat(it.token).isNotNull() }
        assertThat(savedRules.map { it.copy(token = null) }).isEqualTo(collection.rules.single().rules)
        assertThat(get<GetImportRulesResponse>(IMPORT_RULES_PATH).importRules).isEqualTo(saved)
    }

    @Test
    fun `save rejects invalid rules with a bad request`() {
        val collection = ImportRules(
            rules = listOf(
                FieldImportRules(
                    field_ = ImportRuleFieldProto.CASE_PACK_SIZE,
                    rules = listOf(
                        ImportRuleProto(conditionType = ImportRuleConditionTypeProto.DEFAULT, fieldValue = "0"),
                    ),
                ),
            ),
        )

        val statusCode = httpClient.newCall(
            buildRequest(IMPORT_RULES_PATH) {
                post(
                    gson.toJson(SaveImportRulesRequest(importRules = collection))
                        .toRequestBody(MediaTypes.APPLICATION_JSON.toMediaType()),
                )
            },
        ).execute().use { it.code }

        assertThat(statusCode).isEqualTo(400)
    }

    private inline fun <reified T : Any> get(path: String): T {
        return execute(path) { get() }
    }

    private inline fun <Req : Any, reified Res : Any> post(path: String, body: Req): Res {
        return execute(path) { post(gson.toJson(body).toRequestBody(MediaTypes.APPLICATION_JSON.toMediaType())) }
    }

    private inline fun <reified T : Any> execute(path: String, method: Request.Builder.() -> Unit): T {
        httpClient.newCall(buildRequest(path, method)).execute().use { response ->
            assertThat(response.code).isEqualTo(200)
            return gson.fromJson(response.body.string(), T::class.java)
        }
    }

    private inline fun buildRequest(path: String, method: Request.Builder.() -> Unit): Request {
        return Request.Builder()
            .apply(method)
            .url(jettyService.httpServerUrl.resolve(path)!!)
            .header("Authorization", "Bearer ${salesChannelJwt()}")
            .build()
    }

    private fun salesChannelJwt(): String {
        val now = clock.currentDateTime()
        val issuedAt = Date(now.millis)
        return shopifySalesChannelJwtTestHelper.salesChannelJwtGeneratorForMerchant(
            expirationTime = Date(now.plusMinutes(1).millis),
            notBeforeTime = issuedAt,
            issuedAtTime = issuedAt,
        )
    }
}
