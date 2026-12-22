package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brand.reviews.CoreBrandReviewSettings.MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING
import com.faire.brands.BrandEvent
import com.faire.category.CategoryPathIdentifiers
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.enrichment.products.producers.BrandLocationLabelResolver
import com.faire.enrichment.products.producers.BrowseContext
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.BrandLocation
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.product_tiles.ProductTileSetting.ENABLE_PRODUCT_TILE_LOCATION_LABEL_260804
import com.faire.proto.data.FaireMoney
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Coffee Brand"
private const val BASED_IN_CITY = "Los Angeles"
private const val IMPRESSION_ID = "impression-id"
private const val FIRST_ORDER_MINIMUM_CENTS = 200_00L
private const val REORDER_MINIMUM_CENTS = 100_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentBrandParityTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandLocationLabelResolver: BrandLocationLabelResolver

    @Inject
    private lateinit var productTileEnrichmentProducerGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    private val localProductsContext = RenderingConfigContext(
        browseContext = BrowseContext(
            pathIdentifier = CategoryPathIdentifiers.LOCAL_PRODUCTS,
            filterKeys = listOf(),
            isBrandFirstCategory = false,
        ),
    )

    private data class BrandTileFields(
        val brandToken: String,
        val brandName: String?,
        val minimumOrderAmount: FaireMoney?,
        val brandAvgReviewRating: String?,
        val basedInCity: String?,
        val productAvgBrandReviewRating: String?,
        val productBrandReviewCount: Long?,
    )

    private data class NewAndLegacyBrandFields(
        val new: BrandTileFields,
        val newLocation: BrandLocation,
        val legacy: BrandTileFields,
    )

    @BeforeEach
    fun beforeEach() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_TILE_LOCATION_LABEL_260804, true)
    }

    @Test
    fun `retailers get the brand's token, name and first order minimum`() {
        val brand = createBrand()

        val fields = retailerUserTesterFactory.create().inSession { getNewAndLegacyBrandFields(brand) }

        assertThat(fields.new).isEqualTo(fields.legacy)
        with(fields.new) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(brandName).isEqualTo(BRAND_NAME)
            assertThat(minimumOrderAmount).isEqualToUSD(FIRST_ORDER_MINIMUM_CENTS)
        }
    }

    @Test
    fun `logged-out shoppers get the logged-out minimum and an ungated based-in city`() {
        val brand = createBrand(basedInCity = BASED_IN_CITY)

        val fields = anonymousUserTesterFactory.create().inSession { getNewAndLegacyBrandFields(brand) }

        assertThat(fields.new).usingRecursiveComparison().ignoringFields("basedInCity").isEqualTo(fields.legacy)
        assertThat(fields.new.minimumOrderAmount).isEqualToUSD(FIRST_ORDER_MINIMUM_CENTS)
        assertThat(fields.newLocation.city).isEqualTo(BASED_IN_CITY)
    }

    @Test
    fun `brands with at least the minimum number of reviews get a one-decimal rating and review count`() {
        settingsMutator.writeSingleValue(MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2L)
        val brand = createBrand()
        testSetupHelper.createBrandReviewSummary(brand.token, totalReviews = 2L, overallRating = 3.46f)

        val fields = retailerUserTesterFactory.create().inSession { getNewAndLegacyBrandFields(brand) }

        assertThat(fields.new).isEqualTo(fields.legacy)
        with(fields.new) {
            assertThat(brandAvgReviewRating).isEqualTo("3.5")
            assertThat(productAvgBrandReviewRating).isEqualTo("3.5")
            assertThat(productBrandReviewCount).isEqualTo(2L)
        }
    }

    @Test
    fun `brands under the minimum number of reviews get a review count but no rating`() {
        settingsMutator.writeSingleValue(MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 5L)
        val brand = createBrand()
        testSetupHelper.createBrandReviewSummary(brand.token, totalReviews = 2L, overallRating = 3.5f)

        val fields = retailerUserTesterFactory.create().inSession { getNewAndLegacyBrandFields(brand) }

        assertThat(fields.new).isEqualTo(fields.legacy)
        with(fields.new) {
            assertThat(brandAvgReviewRating).isNull()
            assertThat(productAvgBrandReviewRating).isNull()
            assertThat(productBrandReviewCount).isEqualTo(2L)
        }
    }

    @Test
    fun `surfaces that do not ask for brand ratings get no rating or review count`() {
        settingsMutator.writeSingleValue(MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2L)
        val brand = createBrand()
        testSetupHelper.createBrandReviewSummary(brand.token, totalReviews = 2L, overallRating = 3.5f)

        val fields = retailerUserTesterFactory.create().inSession {
            getNewAndLegacyBrandFields(brand, shouldComputeBrandRatings = false)
        }

        assertThat(fields.new).isEqualTo(fields.legacy)
        with(fields.new) {
            assertThat(brandAvgReviewRating).isNull()
            assertThat(productAvgBrandReviewRating).isNull()
            assertThat(productBrandReviewCount).isNull()
        }
    }

    @Test
    fun `retailers get the brand's based-in city`() {
        val brand = createBrand(basedInCity = BASED_IN_CITY)

        val fields = retailerUserTesterFactory.create().inSession { getNewAndLegacyBrandFields(brand) }

        assertThat(fields.new).isEqualTo(fields.legacy)
        assertThat(fields.new.basedInCity).isEqualTo(BASED_IN_CITY)
    }

    private fun getNewAndLegacyBrandFields(
        brand: BrandEvent,
        shouldComputeBrandRatings: Boolean = true,
    ): NewAndLegacyBrandFields {
        val product = testSetupHelper.createProductForBrand(brand.token)
        val products = listOf(ProductForEnrichment(token = product.token, impressionId = IMPRESSION_ID))

        val enrichedTiles = productTileEnrichmentProducerGraph.produce(
            pageProducts = products,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            shouldComputeBrandRatings = shouldComputeBrandRatings,
        )
        val enrichedBrand = enrichedTiles.brandsByToken.getValue(brand.token)
        val enrichedProduct = enrichedTiles.productTilesByToken.getValue(product.token).product!!
        val enrichedFields = BrandTileFields(
            brandToken = enrichedBrand.token.id,
            brandName = enrichedBrand.name,
            minimumOrderAmount = enrichedBrand.minimumOrderAmount,
            brandAvgReviewRating = enrichedBrand.avgBrandReviewRating,
            basedInCity = brandLocationLabelResolver.resolve(enrichedBrand.location),
            productAvgBrandReviewRating = enrichedProduct.avgBrandReviewRating,
            productBrandReviewCount = enrichedProduct.brandReviewCount,
        )

        val legacyTiles = layoutRpcProductTileDataWithBrandsProducerGraph.produce(
            productTokens = listOf(product.token),
            productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to listOf(product.token)),
            products = products,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            renderingConfigContext = localProductsContext,
            shouldComputeBrandRatings = shouldComputeBrandRatings,
        )
        val legacyBrand = legacyTiles.brands.getValue(brand.token.id)
        val legacyProduct = legacyTiles.products.values.single().single().product!!
        val legacyFields = BrandTileFields(
            brandToken = legacyBrand.token!!,
            brandName = legacyBrand.name,
            minimumOrderAmount = legacyBrand.minimumOrderAmount,
            brandAvgReviewRating = legacyBrand.avgBrandReviewRating,
            basedInCity = legacyBrand.basedInCity,
            productAvgBrandReviewRating = legacyProduct.avgBrandReviewRating,
            productBrandReviewCount = legacyProduct.brandReviewCount,
        )

        return NewAndLegacyBrandFields(
            new = enrichedFields,
            newLocation = enrichedBrand.location,
            legacy = legacyFields,
        )
    }

    private fun createBrand(basedInCity: String? = null): BrandEvent {
        return testSetupHelper.createBrand(
            name = BRAND_NAME,
            firstOrderMinimumAmountCents = FIRST_ORDER_MINIMUM_CENTS,
            reorderMinimumAmountCents = REORDER_MINIMUM_CENTS,
            basedInCity = basedInCity,
            initialProductCount = 0,
        )
    }
}
