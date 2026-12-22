package com.faire.shop_integration.faire.brand.product_match

import com.faire.api.isBadRequest
import com.faire.catalogs.products.deleteProduct
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.BrandProductOptionMatchSearchResponse
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireProductOptionSeed
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class BrandProductOptionMatchesSearchActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `searching option matches when not in a valid state throws BadRequestException`() {
        brandsPosTester.unlinkShopifySalesChannel()
        // Don't run jobs so that we will remain in a LINKING state
        jobPublisher.runJobs(false)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)

        assertThatThrownBy {
            brandsPosTester.searchProductOptionMatches()
        }.isBadRequest("LINKING is not LINKED")
    }

    @Test
    fun `searching option matches with state = null and includeDeletedOptions = true throws BadRequestException`() {
        assertThatThrownBy {
            brandsPosTester.searchProductOptionMatches(state = null, includeDeletedOptions = true)
        }.isBadRequest("Must specify state with includeDeletedOptions = true")
    }

    @Test
    fun `searching option matches returns correct information with no query`() {
        searchingOptionMatchesTest(brandsPosTester)
    }

    @Test
    fun `searching option matches do not return pos data from an unmatched product option that was previously matched`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleAutomaticProductMatching(true)

        val (shopifyProduct, _) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()

        val searchMatchesResponse = brandsPosTester.searchProductOptionMatches(
            paginationData = RequestPaginationData(pageSize = 2L),
        )

        with(searchMatchesResponse.matches.single()) {
            assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            assertThat(pos_product_option).isNotNull()
        }

        // Remove the match
        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.unlistProduct(shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()
        shopifyWebhookService.toggleWebhooks(false)

        val searchMatchesResponseAfterUnmatching = brandsPosTester.searchProductOptionMatches(
            paginationData = RequestPaginationData(pageSize = 2L),
        )

        with(searchMatchesResponseAfterUnmatching.matches.single()) {
            assertThat(match_status).isEqualTo(MatchStatus.UNMATCHED)
            assertThat(pos_product_option).isNull()
        }
    }

    @Test
    fun `search response paginates correctly`() {
        brandsPosTester.toggleAutomaticProductMatching(false)
        repeat(11) {
            brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        }

        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.searchProductOptionMatches(
            paginationData = RequestPaginationData(pageSize = 2L),
        ).assertPaginationData(expPageCount = 6L, expPageSize = 2L, expPageNumber = 1L, expTotalResults = 11L)

        brandsPosTester.searchProductOptionMatches(
            paginationData = RequestPaginationData(pageSize = 5L, pageNumber = 2L),
        ).assertPaginationData(expPageCount = 3L, expPageSize = 5L, expPageNumber = 2L, expTotalResults = 11L)

        brandsPosTester.searchProductOptionMatches(
            paginationData = RequestPaginationData(pageSize = 15L),
        ).assertPaginationData(
            expPageCount = 1L,
            expPageSize = 15L,
            expPageNumber = 1L,
            expTotalResults = 11L,
            nextRequestNull = true,
        )
    }

    @Test
    fun `search items with query string by name or sku`() {
        val magicString = "Magic String"

        val matchingByOptionName = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            options = listOf(
                FaireProductOptionSeed(
                    brandCode = null,
                    variations = listOf(ProductVariation(name = "Style", value_ = "OptionName$magicString")),
                ),
            ),
        )
        val matchingByProductName = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            name = "ProductName$magicString",
        )
        val matchingBySku = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            options = listOf(FaireProductOptionSeed(brandCode = "SKU$magicString")),
        )

        brandsPosTester.runFaireBrandPullTasks()

        var queryMatches = brandsPosTester.searchProductOptionMatches(query = magicString).matches
        assertThat(queryMatches).hasSize(3)

        queryMatches = brandsPosTester.searchProductOptionMatches(
            query = "Name$magicString",
        ).matches
        assertThat(queryMatches).hasSize(2)
        assertThat(queryMatches.map { it.match?.product_name }).containsExactlyInAnyOrder(
            matchingByOptionName.name,
            matchingByProductName.name,
        )

        queryMatches = brandsPosTester.searchProductOptionMatches(query = "SKU").matches
        assertThat(queryMatches.single().match?.product_name).isEqualTo(matchingBySku.name)
    }

    @Test
    fun `searching items optionally includes deleted matches`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleAutomaticProductMatching(true)

        val faireProduct1 = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val (shopifyProduct, faireProduct2) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val (_, faireProduct3) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireProduct3.options.single().brandCode,
                    ),
                ),
            ),
        )

        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()

        clock.advance(1, TimeUnit.DAYS)

        val undeletedFaireOption = faireProduct1.options.single()

        val deletedFromBothOption = faireProduct2.options.single()
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct2.token!!.toToken(),
        )
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProduct.id!!)

        val deletedFromFaireOption = faireProduct3.options.single()
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct3.token!!.toToken(),
        )

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        // Verify that the matches were marked as deleted
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).list()) {
                assertThat(single { it.faire_product_option.token.id == deletedFromBothOption.token }.match_status)
                    .isEqualTo(MatchStatus.DELETED)
                assertThat(single { it.faire_product_option.token.id == deletedFromFaireOption.token }.match_status)
                    .isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
                assertThat(single { it.faire_product_option.token.id == undeletedFaireOption.token }.match_status)
                    .isEqualTo(MatchStatus.UNMATCHED)
            }
        }

        // by default it shouldn't return deleted options
        with(brandsPosTester.searchProductOptionMatches().matches.single()) {
            assertThat(match?.product_option_token).isEqualTo(undeletedFaireOption.token)
            assertThat(match?.productToken).isEqualTo(faireProduct1.token)
            assertThat(match_status).isEqualTo(MatchStatus.UNMATCHED)
        }

        // With includeDeletedOptions = true, it should return deleted options.
        val optionTokenWithMatchStatus = brandsPosTester.searchProductOptionMatches(
            state = StateCategory.UNLINKED,
            includeDeletedOptions = true,
        ).matches.map { it.match!!.product_option_token!! to it.match_status!! }

        assertThat(optionTokenWithMatchStatus).containsExactlyInAnyOrder(
            undeletedFaireOption.token!! to MatchStatus.UNMATCHED,
            deletedFromFaireOption.token!! to MatchStatus.DELETED_FROM_FAIRE,
            deletedFromBothOption.token!! to MatchStatus.DELETED,
        )
    }

    @Test
    fun `searching items sorts by MatchStatus UNMATCHED, MATCHED, IGNORED`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        searchingItemsSortsByMatchStatus(brandsPosTester)
    }

    @Test
    fun `searching items sorts by MatchStatus UNMATCHED, MATCHED, IGNORED with new Shopify publishing flow and includeIgnoredInUnlinkedOptions is false`() {
        searchingItemsSortsByMatchStatus(brandsPosTester, includeIgnoredInUnlinkedOptions = false)
    }

    @Test
    fun `searching items sorts by MatchStatus UNMATCHED, MATCHED, IGNORED with new Shopify publishing flow and includeIgnoredInUnlinkedOptions is true`() {
        searchingItemsSortsByMatchStatus(brandsPosTester, includeIgnoredInUnlinkedOptions = true)
    }

    @Test
    fun `searching items sorts by MatchStatus UNMATCHED, MATCHED, IGNORED with new Shopify publishing flow and includeIgnoredInUnlinkedOptions is null`() {
        searchingItemsSortsByMatchStatus(brandsPosTester, includeIgnoredInUnlinkedOptions = null)
    }

    @Test
    fun `searching items sorts by requires review within products`() {
        val (_, faireProduct1) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfUnmatchedVariants = 1,
        )
        val (_, faireProduct2) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfUnmatchedVariants = 1,
        )

        val faireProduct1Options = faireProduct1.options
        val faireProduct2Options = faireProduct2.options

        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticProductMatching(true)

        with(
            brandsPosTester.searchProductOptionMatches(
                paginationData = RequestPaginationData(pageSize = 10L),
            ),
        ) {
            assertThat(matches).hasSize(4)
            assertThat(matches.take(2)).allMatch { it.match_status == MatchStatus.UNMATCHED }
            assertThat(matches.take(2).map { it.match?.product_option_token })
                .containsExactlyInAnyOrder(faireProduct1Options.last().token, faireProduct2Options.last().token)
            assertThat(matches.takeLast(2)).allMatch { it.match_status == MatchStatus.MATCHED }
            assertThat(matches.takeLast(2).map { it.match?.product_option_token })
                .containsExactlyInAnyOrder(faireProduct1Options.first().token, faireProduct2Options.first().token)
        }
    }

    @Test
    fun `search matches by brand order token`() {
        val faireProductInOrder = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireOptionInOrder = faireProductInOrder.options.single()
        val faireProductNotInOrder = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireOptionNotInOrder = faireProductNotInOrder.options.single()
        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOptionInOrder.token,
                        productToken = faireProductInOrder.token,
                    ),
                ),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()

        with(brandsPosTester.searchProductOptionMatches()) {
            assertThat(matches).hasSize(2)
            assertThat(matches.map { it.match?.product_option_token })
                .containsExactlyInAnyOrder(faireOptionInOrder.token, faireOptionNotInOrder.token)
            for (details in matches) {
                assertThat(details.pos_product_option).isNull()
            }

            val matchInOrder = matches.single { it.match?.product_option_token == faireOptionInOrder.token }
            assertThat(matchInOrder.unsynced_brand_order_tokens)
                .containsExactly(faireOrder.token!!.toToken<BRAND_ORDER>().forCustomer())
        }
        // there's only 1 product option in this order.

        val searchByBrandOrder = brandsPosTester.searchProductOptionMatches(
            brandOrderToken = faireOrder.token,
        )
        assertThat(searchByBrandOrder.matches.single().match?.product_option_token).isEqualTo(faireOptionInOrder.token)
        assertThat(searchByBrandOrder.matches.single().match?.productToken).isEqualTo(faireProductInOrder.token)
    }

    @Test
    fun `return only tokens of brand order that are blocked on the unlinked match`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireOption = faireProduct.options.single()
        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
            ),
        )
        val shopifyVariant = shopifyClient.addProduct().variants.single()

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        assertThat(brandsPosTester.searchProductOptionMatches().matches.single().unsynced_brand_order_tokens)
            .containsExactly(faireOrder.token!!.toToken<BRAND_ORDER>().forCustomer())

        brandsPosTester.matchSingle(faireOption.token!!.toToken(), shopifyVariant.id.toString())

        assertThat(brandsPosTester.searchProductOptionMatches().matches.single().unsynced_brand_order_tokens).isEmpty()
    }

    @Test
    fun `search excludes deleted products where options are still published`() {
        brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            options = listOf(FaireProductOptionSeed(lifecycleState = Product.LifecycleState.PUBLISHED)),
        )
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(
            brandsPosTester.searchProductOptionMatches(
                state = StateCategory.UNLINKED,
            ).matches,
        ).isEmpty()
    }

    private fun searchingItemsSortsByMatchStatus(
        brandsPosTester: BrandsPosTester,
        includeIgnoredInUnlinkedOptions: Boolean? = null,
    ) {
        val matchingFaireOptionTokens = mutableListOf<String>()
        val unmatchedFaireOptionTokens = mutableListOf<String>()
        val ignoredFaireOptionTokens = mutableListOf<String>()
        repeat(5) {
            val (_, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

            val matchingFaireOption = faireProduct.options.single()
            matchingFaireOptionTokens.add(matchingFaireOption.token!!)

            val unmatchedFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            val ignoredFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            unmatchedFaireOptionTokens.add(unmatchedFaireProduct.options.single().token!!)
            ignoredFaireOptionTokens.add(ignoredFaireProduct.options.single().token!!)
        }

        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticProductMatching(true)

        for (optionToken in ignoredFaireOptionTokens) {
            brandsPosTester.matchSingle(
                productOptionToken = optionToken.toToken(),
                externalOptionId = null,
                matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.IGNORED,
            )
        }

        with(
            brandsPosTester.searchProductOptionMatches(
                paginationData = RequestPaginationData(pageSize = 20L),
            ),
        ) {
            assertThat(matches).hasSize(15)
            assertThat(matches.subList(0, 5)).allMatch { it.match_status == MatchStatus.UNMATCHED }
            assertThat(matches.subList(0, 5).map { it.match?.product_option_token })
                .containsExactlyInAnyOrderElementsOf(unmatchedFaireOptionTokens)

            assertThat(matches.subList(5, 10)).allMatch { it.match_status == MatchStatus.MATCHED }
            assertThat(matches.subList(5, 10).map { it.match?.product_option_token })
                .containsExactlyInAnyOrderElementsOf(matchingFaireOptionTokens)

            assertThat(matches.subList(10, 15)).allMatch { it.match_status == MatchStatus.IGNORED }
            assertThat(matches.subList(10, 15).map { it.match?.product_option_token })
                .containsExactlyInAnyOrderElementsOf(ignoredFaireOptionTokens)
        }

        with(
            brandsPosTester.searchProductOptionMatches(
                state = StateCategory.UNLINKED,
                includeIgnoredInUnlinkedOptions = includeIgnoredInUnlinkedOptions,
            ),
        ) {
            if (productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(brandsPosTester.brandToken) && includeIgnoredInUnlinkedOptions == false) {
                assertThat(matches).hasSize(5)
                assertThat(matches).allMatch { it.match_status == MatchStatus.UNMATCHED }
            } else {
                assertThat(matches).hasSize(10) // includes MatchStatus.IGNORED
                assertThat(matches.subList(0, 5)).allMatch { it.match_status == MatchStatus.UNMATCHED }
                assertThat(matches.subList(5, 10)).allMatch { it.match_status == MatchStatus.IGNORED }
            }
        }
        with(brandsPosTester.searchProductOptionMatches(state = StateCategory.LINKED)) {
            assertThat(matches).hasSize(5)
            assertThat(matches).allMatch { it.match_status == MatchStatus.MATCHED }
        }
        if (productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(brandsPosTester.brandToken) && includeIgnoredInUnlinkedOptions == false) {
            with(
                brandsPosTester.searchProductOptionMatches(
                    state = StateCategory.IGNORED,
                    includeIgnoredInUnlinkedOptions = includeIgnoredInUnlinkedOptions,
                ),
            ) {
                assertThat(matches).hasSize(5)
                assertThat(matches).allMatch { it.match_status == MatchStatus.IGNORED }
            }
        } else {
            assertThatThrownBy {
                brandsPosTester.searchProductOptionMatches(
                    state = StateCategory.IGNORED,
                    includeIgnoredInUnlinkedOptions = includeIgnoredInUnlinkedOptions,
                )
            }.isBadRequest("Sales Channel cannot request state = IGNORED")
        }
    }

    private fun searchingOptionMatchesTest(
        brandsPosTester: BrandsPosTester,
    ) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleAutomaticProductMatching(true)

        val notMatchedFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val notMatchedFaireOption = notMatchedFaireProduct.options.single()

        val (shopifyProduct, matchedFaireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        val matchedFaireOption = matchedFaireProduct.options.single()
        val shopifyOption = shopifyProduct.variants.single()

        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()

        val searchMatchesResponse = brandsPosTester.searchProductOptionMatches(
            paginationData = RequestPaginationData(pageSize = 2L),
        )
        val matches = searchMatchesResponse.matches
        val matchedItemDetails = matches.single { it.match?.product_option_token == matchedFaireOption.token }
        val notMatchedItemDetails = matches.single { it.match?.product_option_token == notMatchedFaireOption.token }

        assertThat(matches).hasSize(2)
        with(matchedItemDetails) {
            assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            assertThat(match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_IMPORT)
            assertThat(unsynced_brand_order_tokens).isEmpty()
        }
        with(notMatchedItemDetails) {
            assertThat(match_status).isEqualTo(MatchStatus.UNMATCHED)
            assertThat(match_source).isNull()
            assertThat(unsynced_brand_order_tokens).isEmpty()
        }
        with(matchedItemDetails.match!!) {
            assertThat(product_name).isEqualTo(matchedFaireProduct.name)
            assertThat(product_option_name).isEqualTo(matchedFaireOption.name)
            assertThat(sku).isEqualTo(matchedFaireOption.brandCode)
            assertThat(image_url).isEqualTo(
                matchedFaireOption.images.firstOrNull()?.url ?: matchedFaireProduct.images.firstOrNull()?.url,
            )
        }
        with(notMatchedItemDetails.match!!) {
            assertThat(product_name).isEqualTo(notMatchedFaireProduct.name)
            assertThat(product_option_name).isEqualTo(notMatchedFaireOption.name)
            assertThat(sku).isEqualTo(notMatchedFaireOption.brandCode)
            assertThat(image_url).isEqualTo(notMatchedFaireOption.images.firstOrNull()?.url)
        }
        with(matchedItemDetails.pos_product_option!!) {
            assertThat(pos_product_option_external_id).isEqualTo(shopifyOption.id.toString())
            assertThat(title).isEqualTo(shopifyProduct.title)
            assertThat(sub_title).isEqualTo(shopifyOption.title)
            assertThat(image_url).isEqualTo(shopifyProduct.images.single().src)
            assertThat(sku).isEqualTo(shopifyOption.sku)
            assertThat(is_already_matched).isTrue()
        }
        assertThat(notMatchedItemDetails.pos_product_option).isNull()

        with(searchMatchesResponse.paginationData!!) {
            assertThat(pageCount).isEqualTo(1)
            assertThat(pageSize).isEqualTo(2L)
            assertThat(pageNumber).isEqualTo(1)
            assertThat(totalResults).isEqualTo(2L)
        }

        assertThat(searchMatchesResponse.totalResultsByState).isEqualTo(
            mapOf(
                StateCategory.LINKED.toString() to 1L,
                StateCategory.UNLINKED.toString() to 1L,
            ),
        )
    }
}

private fun BrandProductOptionMatchSearchResponse.assertPaginationData(
    expPageCount: Long,
    expPageSize: Long,
    expPageNumber: Long,
    expTotalResults: Long,
    nextRequestNull: Boolean = false,
) {
    with(paginationData!!) {
        assertThat(pageCount).isEqualTo(expPageCount)
        assertThat(pageSize).isEqualTo(expPageSize)
        assertThat(pageNumber).isEqualTo(expPageNumber)
        assertThat(totalResults).isEqualTo(expTotalResults)
    }
    if (nextRequestNull) {
        assertThat(nextRequest).isNull()
    } else {
        with(nextRequest!!.paginationData!!) {
            assertThat(pageSize).isEqualTo(expPageSize)
            assertThat(pageNumber).isEqualTo(expPageNumber + 1)
        }
    }
}
