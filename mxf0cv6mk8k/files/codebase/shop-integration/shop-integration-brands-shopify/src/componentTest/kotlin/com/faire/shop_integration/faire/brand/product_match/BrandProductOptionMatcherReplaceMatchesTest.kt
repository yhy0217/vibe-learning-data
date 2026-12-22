package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.FaireProductOptionSeed
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Covers [BrandProductOptionMatcher.runAutomaticSkuMatcher]'s reconciliation of a freshly
 * computed [com.faire.shop_integration.match.MatchedPair] list against existing match rows (see
 * [SkuMatchReconciliationResolver]). The trigger that calls `runAutomaticSkuMatcher` differs
 * between the Faire side (debounced job) and the Shopify side
 * (`BrandAutomaticSKUMatchingPosSyncEventListener`), but the reconciliation behavior itself does
 * not depend on which side triggered it, so this test calls the matcher directly rather than
 * going through either trigger.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class BrandProductOptionMatcherReplaceMatchesTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var brandProductOptionMatcher: BrandProductOptionMatcher

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var migratorService: TestMigratorService

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.toggleAutomaticSkuMatching(false)
    }

    @Test
    fun `creates a match for an unmatched option when a unique sku pair is found`() {
        val faireProductOption = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            .options.single()
        val shopifyProductOption = shopifyClient.addProduct(
            ShopifyProduct(variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode))),
        ).variants.single()
        pullBothSides()
        enableAutomaticMatchingWithoutTriggeringSkuMatcher()

        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())

        with(matchFor(faireProductOption.token!!)) {
            assertThat(posOptionExternalId).isEqualTo(shopifyProductOption.id.toString())
            assertThat(matchStatus).isEqualTo(MatchStatus.MATCHED)
            assertThat(matchSource).isEqualTo(BrandMatchSource.AUTOMATIC_BY_SKU)
        }
    }

    @Test
    fun `does not overwrite an existing match when a duplicate faire sku later appears`() {
        val faireProductOption = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            .options.single()
        val shopifyProductOption = shopifyClient.addProduct(
            ShopifyProduct(variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode))),
        ).variants.single()
        pullBothSides()
        enableAutomaticMatchingWithoutTriggeringSkuMatcher()
        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())
        assertThat(matchFor(faireProductOption.token!!).matchStatus).isEqualTo(MatchStatus.MATCHED)

        brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            options = listOf(FaireProductOptionSeed(brandCode = faireProductOption.brandCode)),
        )
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())

        with(matchFor(faireProductOption.token!!)) {
            assertThat(posOptionExternalId).isEqualTo(shopifyProductOption.id.toString())
            assertThat(matchStatus).isEqualTo(MatchStatus.MATCHED)
            assertThat(matchSource).isEqualTo(BrandMatchSource.AUTOMATIC_BY_SKU)
        }
    }

    @Test
    fun `does not overwrite an existing match when its sku is later removed from the faire option`() {
        val faireProductOption = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            .options.single()
        val shopifyProductOption = shopifyClient.addProduct(
            ShopifyProduct(variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode))),
        ).variants.single()
        pullBothSides()
        enableAutomaticMatchingWithoutTriggeringSkuMatcher()
        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())
        assertThat(matchFor(faireProductOption.token!!).matchStatus).isEqualTo(MatchStatus.MATCHED)

        transactor.callPrimary { session ->
            val dbFaireOption = FaireBrandProductOptionQueries.findAllByTokens(
                session,
                listOf(faireProductOption.token!!.toToken()),
            ).single()
            dbFaireOption.sku = null
            session.update(dbFaireOption)
        }

        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())

        with(matchFor(faireProductOption.token!!)) {
            assertThat(posOptionExternalId).isEqualTo(shopifyProductOption.id.toString())
            assertThat(matchStatus).isEqualTo(MatchStatus.MATCHED)
            assertThat(matchSource).isEqualTo(BrandMatchSource.AUTOMATIC_BY_SKU)
        }
    }

    @Test
    fun `does not overwrite an existing match with a different automatically-detected candidate`() {
        val faireProductOption = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            .options.single()
        val originalShopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode))),
        )
        pullBothSides()
        enableAutomaticMatchingWithoutTriggeringSkuMatcher()
        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())
        assertThat(matchFor(faireProductOption.token!!).matchStatus).isEqualTo(MatchStatus.MATCHED)

        shopifyClient.updateProduct(
            originalShopifyProduct.copy(
                variants = listOf(originalShopifyProduct.variants.single().copy(sku = "NOT_${faireProductOption.brandCode}")),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode))),
        )
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runShopifyProductPullTasks()

        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())

        with(matchFor(faireProductOption.token!!)) {
            assertThat(posOptionExternalId).isEqualTo(originalShopifyProduct.variants.single().id.toString())
            assertThat(matchStatus).isEqualTo(MatchStatus.MATCHED)
            assertThat(matchSource).isEqualTo(BrandMatchSource.AUTOMATIC_BY_SKU)
        }
    }

    @Test
    fun `does nothing when automatic product matching is disabled on the brand link`() {
        val faireProductOption = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            .options.single()
        shopifyClient.addProduct(
            ShopifyProduct(variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode))),
        )
        pullBothSides()
        // Automatic product matching stays disabled (default from setup()).

        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())

        assertThat(matchFor(faireProductOption.token!!).matchStatus).isEqualTo(MatchStatus.UNMATCHED)
    }

    private fun pullBothSides() {
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()
    }

    private fun enableAutomaticMatchingWithoutTriggeringSkuMatcher() {
        transactor.callPrimary { session ->
            BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!.enableAutomaticProductMatching()
        }
    }

    private fun matchFor(faireOptionToken: String): MatchSnapshot =
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbMatch = session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
                .single { it.faire_product_option.token.id == faireOptionToken }
            MatchSnapshot(
                posOptionExternalId = dbMatch.pos_product_option?.external_id,
                matchStatus = dbMatch.match_status,
                matchSource = dbMatch.match_source,
            )
        }

    private data class MatchSnapshot(
        val posOptionExternalId: String?,
        val matchStatus: MatchStatus,
        val matchSource: BrandMatchSource?,
    )
}
