package com.faire.layout.retailer_assistant

import com.faire.badges.BadgeDataProviderV2
import com.faire.badges.GuidepostSetting.PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511
import com.faire.badges.GuidepostSetting.SHOPIFY_BESTSELLER_ENABLED_260131
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.TestSessionDataProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.LOADER
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Reason
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.Action
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional
import javax.servlet.http.HttpServletRequest

private const val GIFT_STORE_GROUP = "Gifts, Crafts & Stationery"
private const val APPAREL_STORE_GROUP = "Apparel & Fashion"
private const val HOME_STORE_GROUP = "Home, Furniture & Garden"

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductBadgesAndBiSignalsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var service: RetailerAssistantProductsAndBrandsService

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var badgeDataProviderV2: BadgeDataProviderV2

    @Inject
    private lateinit var productBISignalsDynamoBackedDataProvider: ProductBISignalsDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Test
    fun `returns product performance signals without recording badge experiment exposures`() {
        settingsMutator.writeSingleValue(PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511, false)
        settingsMutator.writeConfiguration(SHOPIFY_BESTSELLER_ENABLED_260131) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control("control") {
                    ratio = ZERO_PERCENT
                    value = false
                }
                treatment("treatment") {
                    ratio = ONE_HUNDRED_PERCENT
                    value = true
                }
            }
        }
        val brand = testSetupHelper.createBrand(name = "Brand Co")
        val bestsellerAndTrending = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val legacyAndSingleGroup = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val unmappedOnlyGroup = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val noSignals = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val draftProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = DRAFT,
        )
        val retailer = testSetupHelper.createRetailer()

        dataProviderTester.insertIntoDynamo(
            badgeDataProviderV2,
            keyToValue = mapOf(
                bestsellerAndTrending.token to listOf(
                    BadgeType.FAIRE_BESTSELLER,
                    BadgeType.BRAND_BESTSELLER,
                    BadgeType.SHOPIFY_BESTSELLER,
                ),
                legacyAndSingleGroup.token to listOf(
                    BadgeType.FAIRE_BESTSELLER_V2_1,
                    BadgeType.BRAND_BESTSELLER_V2_2,
                ),
                draftProduct.token to listOf(BadgeType.FAIRE_BESTSELLER),
            ),
        )
        dataProviderTester.insertIntoDynamo(
            productBISignalsDynamoBackedDataProvider,
            keyToValue = mapOf(
                bestsellerAndTrending.token to ProductBISignalsEntry(
                    isTrending = true,
                    bestsellerStoreGroups = listOf(
                        "",
                        "(Unmapped/General)",
                        GIFT_STORE_GROUP,
                        APPAREL_STORE_GROUP,
                        " $GIFT_STORE_GROUP ",
                    ),
                ),
                legacyAndSingleGroup.token to ProductBISignalsEntry(
                    isTrending = false,
                    bestsellerStoreGroups = listOf(HOME_STORE_GROUP),
                ),
                unmappedOnlyGroup.token to ProductBISignalsEntry(
                    isTrending = false,
                    bestsellerStoreGroups = listOf("   ", "(Unmapped/General)", " (unmapped/general) "),
                ),
                draftProduct.token to ProductBISignalsEntry(isTrending = true),
            ),
        )
        settingAssignmentRecorder.reset()

        val response = fetch(
            productTokens = setOf(
                bestsellerAndTrending.token,
                legacyAndSingleGroup.token,
                unmappedOnlyGroup.token,
                noSignals.token,
                draftProduct.token,
            ),
            retailerToken = retailer.token,
        )

        assertThat(response.productsByToken).containsOnlyKeys(
            bestsellerAndTrending.token.id,
            legacyAndSingleGroup.token.id,
            unmappedOnlyGroup.token.id,
            noSignals.token.id,
        )
        assertThat(response.productsByToken.getValue(bestsellerAndTrending.token.id).performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = true,
                isBrandBestSeller = true,
                isTrending = true,
                bestsellerStoreGroups = listOf(GIFT_STORE_GROUP, APPAREL_STORE_GROUP),
            ),
        )
        assertThat(response.productsByToken.getValue(legacyAndSingleGroup.token.id).performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = false,
                bestsellerStoreGroups = listOf(HOME_STORE_GROUP),
            ),
        )
        assertThat(response.productsByToken.getValue(unmappedOnlyGroup.token.id).performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = false,
                bestsellerStoreGroups = listOf(),
            ),
        )
        assertThat(response.productsByToken.getValue(noSignals.token.id).performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = false,
                bestsellerStoreGroups = listOf(),
            ),
        )
        assertThat(response.hiddenOrUnknownProductTokens).containsExactly(draftProduct.token.id)
        settingAssignmentRecorder.assertNoAssignments(SHOPIFY_BESTSELLER_ENABLED_260131)
    }

    @Test
    fun `fails open leaving BI fields unset while preserving badge fields on product_bi_signals DynamoDB error`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val retailer = testSetupHelper.createRetailer()
        dataProviderTester.insertIntoDynamo(
            badgeDataProviderV2,
            keyToValue = mapOf(product.token to listOf(BadgeType.FAIRE_BESTSELLER)),
        )
        val failure = IllegalStateException("ProvisionedThroughputExceededException")
        faireDynamoDBClient.failItemReadsFrom(
            productBISignalsDynamoBackedDataProvider.getTableName(),
            failure,
        )

        val response = try {
            fetch(
                productTokens = setOf(product.token),
                retailerToken = retailer.token,
            )
        } finally {
            faireDynamoDBClient.clearItemReadFailures()
        }

        with(response.productsByToken.getValue(product.token.id).performance!!) {
            assertThat(isFaireBestSeller).isTrue()
            assertThat(isBrandBestSeller).isFalse()
            assertThat(isTrending).isNull()
            assertThat(bestsellerStoreGroups).isEmpty()
        }
        val failureLogs = TestErrorAppender.takeLastEntriesContaining { entry ->
            generateSequence(entry.throwable) { it.cause }.any { it === failure }
        }
        assertThat(failureLogs.map { it.message }).contains("Could not load from dynamo")
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BI_SIGNALS, REASON withValue Reason.FAILURE)
            .hasCountOf(1)
    }

    private fun fetch(
        productTokens: Set<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        val sessionData = sessionDataProvider.set(
            user = BasicUser(token = Token.generate<USER>().id),
            retailerToken = retailerToken,
        )
        return actionScope.create(
            mapOf(
                keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
                seedMapEntry(Optional.empty<HttpServletRequest>()),
            ),
        ).inScope {
            service.batchFetch(
                request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                    productTokens = productTokens.map { it.id },
                ),
                retailerToken = retailerToken,
            )
        }
    }
}
