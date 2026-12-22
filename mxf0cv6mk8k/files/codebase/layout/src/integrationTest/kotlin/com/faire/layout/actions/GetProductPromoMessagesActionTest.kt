package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.http.InternalServicesUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.layout.LayoutProductPromoMessagesSettings.ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.services.GetProductPromoMessagesRequest
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.misk.TestEndpointInvoker
import com.faire.pdp.ProductPageSetting
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BACKEND_CALLER_IDENTITY = "backend-web.backend.serviceaccount.identity.linkerd.cluster.local"
private const val C1 = "margin_home"
private const val C2 = "$C1|decor"
private const val C3 = "$C2|candles"
private const val TAXONOMY_TYPE = "Candles"
private const val OPTIONS_TABLE = "shared.good_margin_flag_options"
private const val MEDIANS_TABLE = "shared.good_margin_flag_category_medians"
private const val CATEGORY_PATH_KEY = "category_path"
private const val MARKET_KEY = "market"

@TagProductArea(ProductArea.BRAND_PROMOS)
@MiskTest(startService = true)
internal class GetProductPromoMessagesActionTest {
    @MiskTestModule
    val module = Modules.override(TestLayoutAppModule()).with(TestSessionDataProviderModule(TestSessionDataProviderType.GLOBAL))

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    /**
     * The gate short-circuits before any replica read, which is why an unseeded product token is enough here.
     * With the gate on, the same token would now reach the response fetcher and fail to resolve
     * the product — so this case also pins that the gate is checked first.
     */
    @Test
    fun `empty response is returned when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727, false)

        val response = retailerUser.getProductPromoMessages(Token.generate<PRODUCT>())

        assertThat(response).isEqualTo(ProductPromoMessagesResponse())
    }

    @Test
    fun `only a qualifying option adds a margin flag to the HTTP response`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727, true)
        settingsMutator.writeSingleValue(ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        val (productToken, optionToken) = setUpQualifyingOption()
        fun get(option: String? = null): ProductPromoMessagesResponse = retailerUser.inSession {
            endpointInvoker.get<ProductPromoMessagesResponse>(
                path = "/api/v3/layout/product-promo-messages/${productToken.id}",
                queries = if (option == null) mapOf() else mapOf("option_token" to option),
            )!!
        }

        val ordinary = get()
        assertThat(ordinary.promoMessages).isNotEmpty()
        assertThat(get(Token.generate<PREPACK>().id)).isEqualTo(ordinary)
        assertThat(get("malformed")).isEqualTo(ordinary)
        val selected = get(optionToken.id)
        assertThat(selected.copy(marginFlag = null)).isEqualTo(ordinary)
        with(selected.marginFlag!!) {
            assertThat(optionMarginPct).isEqualTo(50.0)
            assertThat(bannerText).isEqualTo("50% gross margin, above category median")
        }
    }

    @Test
    fun `the backend RPC serves a margin flag for a qualifying web request`() {
        val (productToken, optionToken) = setUpQualifyingOption()
        val request = GetProductPromoMessagesRequest(productToken = productToken.id, optionToken = optionToken.id, appOs = "")
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(
                InternalServicesUtils.SERVICE_HEADER to BACKEND_CALLER_IDENTITY,
                AppHeaders.APP_OS to AppHeaders.APP_OS_IOS,
            ),
        ) {
            val response = retailerUser.action<GetLayoutV3Action>().GetProductPromoMessages(request)
            assertThat(response.marginFlag!!.optionMarginPct).isEqualTo(50.0)
        }
    }

    private fun setUpQualifyingOption(): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> = with(testSetupHelper) {
        settingsMutator.writeSingleValue(ProductPageSetting.GOOD_MARGIN_FLAG_XP_261130, true)
        val breadcrumb = listOf(C1 to "Margin Home", C2 to "Decor", C3 to TAXONOMY_TYPE)
        for ((index, node) in breadcrumb.withIndex()) {
            createCategoryTreeNode(
                pathIdentifier = node.first,
                englishDisplayName = node.second,
                treeLevel = index + 1,
                parentNodePathIdentifier = breadcrumb.getOrNull(index - 1)?.first,
                withLocaleKeysForLocalizedData = setOf(ENGLISH),
            )
        }
        linkCategoryTreeNodeToTaxonomyType(listOf(C3), TAXONOMY_TYPE)
        val brand = createBrand()
        createBrandPromoCollection(brand.token, childPromos = listOf(createBrandPromo(freeShipping = true)))
        val product = createProductForBrand(brand.token, taxonomyType = TAXONOMY_TYPE, createProductOption = false)
        val option = createProductOption(productToken = product.token, brandToken = brand.token)
        faireDynamoDBClient.createTable(OPTIONS_TABLE, DynamoDBKeySchema(partitionKeyName = "product_option_token"))
        faireDynamoDBClient.createTable(MEDIANS_TABLE, DynamoDBKeySchema(CATEGORY_PATH_KEY, MARKET_KEY))
        faireDynamoDBClient.putItem(
            tableName = MEDIANS_TABLE,
            key = DynamoDBKey(CATEGORY_PATH_KEY to C3, MARKET_KEY to "USA"),
            attributes = mapOf("peer_median_pct" to 0.4, "peer_level" to "C3", "peer_category_name" to TAXONOMY_TYPE),
        )
        product.token to option.token
    }
}
