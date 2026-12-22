package com.faire.layout_compiler.product_tiles

import com.faire.address.Country.USA
import com.faire.address.RetailerRegions
import com.faire.brand.reviews.CoreBrandReviewSettings.MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.TestSetupHelper.Companion.SIMPLE_MEMBERSHIP
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.badges.Badge
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Membership
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.products.PromotedType
import com.faire.retailers.EventSubscriptionEvent
import com.faire.retailers.insider.MembershipEligibility
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatNoException
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutRpcProductTileDataWithBrandsProducerGraphTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(
            name = "Coffee Brand",
            // firstActiveAt is older than INSIDER_EXCLUSIVITY_DURATION (2 days) so the brand is not
            // treated as insider-exclusive and does not get a NEW_ARRIVALS_FREE_SHIPPING faire-funded
            // promo, which would otherwise outrank Insider free shipping under dedup and suppress
            // the insider label.
            firstActiveAt = clock.currentDateTime().minusDays(30),
            firstOrderMinimumAmountCents = 200_00,
            reorderMinimumAmountCents = 100_00,
            shipsFromCountry = USA,
            forbidsOnlineOnlyRetailers = true,
            initialProductCount = 0,
            isCurrentlyTopShop = true,
        )
    }

    @Test
    fun `base test for LayoutRpcProductTileDataWithBrandsProducerGraph`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
            createProductOption = false,
        )

        listOf("blue", "black").mapIndexed { index, color ->
            testSetupHelper.createProductOption(
                productToken = product.token,
                brandCode = "$color-code",
                variations = mapOf("color" to color),
                brandToken = brand.token,
                prices = listOf(
                    Price(
                        geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                        wholesalePrice = moneyOf(5_00L * (index + 1), USD),
                        retailPrice = moneyOf(5_00L * 2 * (index + 1), USD),
                    ),
                ),
            )
        }

        val result = getProductTileDataWithBrands(
            retailerUser,
            product,
            renderingConfig = LegacyRenderingConfig.EVALUATE,
        )

        with(result.products.values.single().single().product!!) {
            assertThat(token).isEqualTo(product.token.id)
            assertThat(name).isEqualTo("Sky Blue Jeans")
            assertThat(preorderable).isFalse()
            assertThat(makerBestSeller).isFalse()
            assertThat(isNew).isTrue()
            assertThat(perStyleMinOrderQuantity).isEqualTo(3L)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
        }

        with(result.products.values.single().single()) {
            assertThat(badgeList!!.badges.single().type).isEqualTo(Badge.BadgeType.NEW_BADGE)
            // product has multiple options, so quickAddText should be "Choose Options".
            assertThat(quickAdd!!.quickAddText).isEqualTo("Choose Options")
            assertThat(minOptionWholesalePrice).isEqualTo(moneyOf(5_00L, USD))
            assertThat(minOptionRetailPrice).isEqualTo(moneyOf(10_00L, USD))
            assertThat(minOptionBrandCode).isEqualTo("blue-code")
            // EVALUATE scope shows case size text; perStyleMinOrderQuantity is 3
            assertThat(caseSizeText).isEqualTo("Min qty 3")
        }

        val assertedBrandMinimumOrder = brand.minimums
            ?.single { it.retailerRegion == RetailerRegions.USA_RETAILER_REGION }
            ?.firstOrderMinimum
        with(result.brands.values.single()) {
            assertThat(token).isEqualTo(brand.token.id)
            assertThat(name).isEqualTo("Coffee Brand")
            assertThat(profileImage).isEqualTo(brand.profileImage)
            assertThat(minimumOrderAmount).isEqualTo(assertedBrandMinimumOrder)
            assertThat(shipsFromCountry).isEqualTo(USA.iso3166alpha3.name)
            assertThat(basedIn).isEqualTo(USA.iso3166alpha3.name)
            assertThat(forbidsOnlineOnlyRetailers).isTrue()
            assertThat(activeProductsCount).isEqualTo(1)
            assertThat(isTopShop).isTrue()
            assertThat(insiderBenefits).isEqualTo(ApplicableMembershipBenefits(discountPercentage = 0))
        }
    }

    @Test
    fun `insider info will show in brand tile`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
        )

        setUpInsiderMembershipForRetailer(retailerUser.token)

        val result = getProductTileDataWithBrands(retailerUser, product)

        with(result.brands.values.single()) {
            assertThat(insiderBenefits)
                .isEqualTo(ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING), discountPercentage = 0))
            assertThat(insiderLabel).isEqualTo(InsiderLabel(text = "Free shipping"))
        }
    }

    @Test
    fun `highlighted brands for promotion info will appear on brand tiles`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
        )
        testSetupHelper.createPromotionalEvent(
            startAt = clock.currentDateTime(),
            endAt = clock.currentDateTime().plusDays(5),
        )
        testSetupHelper.createMarketPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountBps = 15_00,
                ),
            ),
        )

        val result = getProductTileDataWithBrands(retailerUser, product)

        assertThat(result.brands.getValue(brand.token.id).isHighlightedBrandForPromotionalEvent).isTrue()
    }

    @Test
    fun `brand rating info will appear on brand tiles`() {
        settingsMutator.writeSingleValue(MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2L)
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
        )
        testSetupHelper.createBrandReviewSummary(brand.token, totalReviews = 2, overallRating = 3.5f)
        val result = getProductTileDataWithBrands(retailerUser, product)

        assertThat(result.brands.getValue(brand.token.id).avgBrandReviewRating).isEqualTo("3.5")
    }

    @Test
    fun `ProductForEnrichment ordering is preserved in graph`() {
        val product1 = testSetupHelper.createProductForBrand(brand.token)
        val product2 = testSetupHelper.createProductForBrand(brand.token)
        val productForEnrichment1 = createProduct(
            token = product1.token,
            isPromoted = true,
            promotedTypeList = PromotedTypeList(promotedTypes = listOf(PromotedType.ADS)),
            impressionId = "xyz",
        )

        val productForEnrichment2 = createProduct(
            token = product2.token,
            isPromoted = false,
            impressionId = "abc",
        )

        val retailerUser = retailerUserTesterFactory.create()
        val productTiles = retailerUser.inSession {
            layoutRpcProductTileDataWithBrandsProducerGraph.produce(
                productTokens = listOf(product1.token, product2.token),
                productsAlreadyEnhanced = false,
                productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to listOf(product1.token, product2.token)),
                retrievalAndRankingDebugInfo = null,
                shouldComputeBrandRatings = true,
                products = listOf(productForEnrichment1, productForEnrichment2),
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        }.products.values.single()

        assertThat(productTiles).hasSize(2)
        with(productTiles[0].product!!) {
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).containsExactly(PromotedType.ADS)
            assertThat(impressionId).isEqualTo("xyz")
        }

        with(productTiles[1].product!!) {
            assertThat(isPromoted).isFalse()
            assertThat(promotedBy).isEmpty()
            assertThat(impressionId).isEqualTo("abc")
        }
    }

    @Test
    fun `out of stock single option products can subscribe to back in stock from the tile`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            state = Product.State.SALES_PAUSED,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
        )

        with(getProductTileDataWithBrands(retailerUser, product).products.values.single().single()) {
            assertThat(this.product!!.isSubscribedToBackInStockNotification).isFalse()
            assertThat(quickAdd!!.quickAddOption!!.optionToken).isEqualTo(option.token.id)
        }

        eventBus.simulatePublish(
            EventSubscriptionEvent(
                version = 1,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                eventIdentifier = option.token.id,
                recipientIdentifier = retailerUser.userToken.id,
                completedAt = null,
                deletedByRecipient = false,
                createdAt = clock.currentDateTime(),
            ),
        )

        with(getProductTileDataWithBrands(retailerUser, product).products.values.single().single()) {
            assertThat(this.product!!.isSubscribedToBackInStockNotification).isTrue()
        }
    }

    @Test
    fun `out of stock multi option products cannot subscribe to back in stock from the tile`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            state = Product.State.SALES_PAUSED,
            createProductOption = false,
        )
        repeat(2) {
            testSetupHelper.createProductOption(
                productToken = product.token,
                brandToken = brand.token,
                state = Product.State.SALES_PAUSED,
            )
        }

        with(getProductTileDataWithBrands(retailerUser, product).products.values.single().single()) {
            assertThat(this.product!!.isSubscribedToBackInStockNotification).isNull()
            assertThat(quickAdd!!.quickAddOption).isNull()
        }
    }

    private fun getProductTileDataWithBrands(
        retailerUser: RetailerUserTester,
        product: ProductEvent,
        renderingConfig: LegacyRenderingConfig = LegacyRenderingConfig.DISCOVER,
    ): ProductTileDataWithBrands {
        return retailerUser.inSession {
            layoutRpcProductTileDataWithBrandsProducerGraph.produce(
                productTokens = listOf(product.token),
                productsAlreadyEnhanced = false,
                productsByRenderingConfig = mapOf(renderingConfig to listOf(product.token)),
                retrievalAndRankingDebugInfo = null,
                shouldComputeBrandRatings = true,
                products = listOf(createProduct(product.token)),
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        }
    }

    private fun createProduct(
        token: Token<PRODUCT>,
        isPromoted: Boolean = false,
        promotedTypeList: PromotedTypeList = PromotedTypeList(promotedTypes = listOf()),
        impressionId: String? = null,
    ): ProductForEnrichment {
        val rpcProduct = RpcProductProto(
            token = token.id,
            isPromoted = isPromoted,
            promotedTypeList = promotedTypeList,
            productCandidateId = impressionId,
        )
        return ProductForEnrichment.fromProto(rpcProduct)
    }

    private fun setUpInsiderMembershipForRetailer(retailerUserToken: Token<RETAILER>) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUserToken,
            brand.token,
            FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
        )

        testSetupHelper.updateRetailer(retailerUserToken) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
                latestMembership = SIMPLE_MEMBERSHIP.copy(
                    active = true,
                    state = Membership.State.ACTIVE,
                ),
            )
        }
    }

    @Test
    fun `products without options will not fail in enrichment`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
            createProductOption = false,
        )

        assertThatNoException().isThrownBy {
            getProductTileDataWithBrands(retailerUser, product)
        }
    }
}
