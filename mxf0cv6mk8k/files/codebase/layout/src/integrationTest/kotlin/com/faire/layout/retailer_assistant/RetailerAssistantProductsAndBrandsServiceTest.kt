package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.address.GeoConstraints.FAIRE_EMPLOYEE_BRAND_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isNotFound
import com.faire.brand.restrictions.CoreBrandRestrictionsSettings.ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProductGeoRestriction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.email.EmailAddress
import com.faire.core.event.ServiceEventFixture
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.exclusivity.metrics.ExclusivityAreaBlockUnresolvedMetric
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.product.FoodAndBeverageAttributeSlugs
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.proto.brand.tags.BrandTag
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Int64Range
import com.faire.proto.data.MoneyRange
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.data.RetailerAssistantProduct.ProductAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.restricted_products.AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES
import com.faire.restricted_products.AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS
import com.faire.restricted_products.TaxonomyRestrictionFixtures
import com.faire.retailers.client.FakeRetailersServiceClient
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.EcoFriendlyAttributeMapper
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN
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
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.util.Optional
import java.util.concurrent.TimeUnit
import javax.servlet.http.HttpServletRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductsAndBrandsServiceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var service: RetailerAssistantProductsAndBrandsService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailersServiceClient: FakeRetailersServiceClient

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var taxonomyRestrictionFixtures: TaxonomyRestrictionFixtures

    @Test
    fun `returns products and brands with prices, counts, and brand fields`() {
        val brand = testSetupHelper.createBrand(
            name = "Brand Co",
            leadTimeDays = 5,
            lowerBoundLeadTimeDays = 6,
            upperBoundLeadTimeDays = 8,
        )
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Stoneware mug",
            description = "A hand-thrown mug.",
            minOrderQuantity = 2L,
            createProductOption = false,
        )
        createOption(product.token, brand.token, "Blue", wholesaleCents = 10_00L, retailCents = 20_00L)
        createOption(product.token, brand.token, "Red", wholesaleCents = 8_00L, retailCents = 20_00L)

        val response = fetch(productTokens = setOf(product.token))

        assertThat(response.productsByToken.keys).containsExactly(product.token.id)
        val returnedProduct = response.productsByToken.getValue(product.token.id)
        with(returnedProduct.basic!!) {
            assertThat(name).isEqualTo("Stoneware mug")
            assertThat(description).isEqualTo("A hand-thrown mug.")
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(brandName).isEqualTo("Brand Co")
        }
        with(returnedProduct.ordering!!) {
            assertThat(minOrderQuantity).isEqualTo(2L)
            assertThat(leadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 6L, upperBound = 8L))
        }
        with(returnedProduct) {
            assertThat(options.map { it.name }).containsExactlyInAnyOrder("Blue", "Red")
            assertThat(wholesalePriceRange).isEqualTo(usdRange(8_00L, 10_00L))
            assertThat(retailPriceRange).isEqualTo(usdRange(20_00L, 20_00L))
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 5_000L, upperBound = 6_000L))
            assertThat(minOrderableUnits).isEqualTo(2L)
            assertThat(minOrderableAmount).isEqualTo(usd(16_00L))
            assertThat(optionCount).isEqualTo(2L)
            assertThat(inStockOptionCount).isEqualTo(2L)
            assertThat(hasPrePacksAvailable).isFalse()
        }
        assertThat(response.brandsByToken.keys).containsExactly(brand.token.id)
        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(name).isEqualTo("Brand Co")
            assertThat(selfReportedLeadTimeDays).isEqualTo(5L)
            assertThat(observedLeadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 6L, upperBound = 8L))
            assertThat(isTopShop).isFalse()
            assertThat(madeInCountry).isEqualTo(ISO3166Alpha3.USA)
        }
        assertThat(response.hiddenOrUnknownProductTokens).isEmpty()
        assertThat(response.hiddenOrUnknownBrandTokens).isEmpty()
    }

    @Test
    fun `reports hidden and unknown products and brands in request order`() {
        val brand = testSetupHelper.createBrand()
        val inactiveBrand = testSetupHelper.createBrand(active = false)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val draft = testSetupHelper.createProductForBrand(brandToken = brand.token, lifecycleState = DRAFT)
        val inactiveBrandProduct = testSetupHelper.createProductForBrand(brandToken = inactiveBrand.token)
        val unknownProductToken = Token.generate<PRODUCT>()
        val unknownBrandToken = Token.generate<BRAND>()

        val response = fetch(
            productTokens = linkedSetOf(draft.token, unknownProductToken, product.token, inactiveBrandProduct.token),
            brandTokens = linkedSetOf(unknownBrandToken, inactiveBrand.token, brand.token),
        )

        assertThat(response.productsByToken.keys).containsExactly(product.token.id)
        assertThat(response.hiddenOrUnknownProductTokens)
            .containsExactly(draft.token.id, unknownProductToken.id, inactiveBrandProduct.token.id)
        assertThat(response.brandsByToken.keys).containsExactly(brand.token.id)
        assertThat(response.hiddenOrUnknownBrandTokens).containsExactly(unknownBrandToken.id, inactiveBrand.token.id)
    }

    @Test
    fun `reports an internal brand and its products as hidden`() {
        val internalBrand = testSetupHelper.createBrand(isInternal = true)
        val internalBrandProduct = testSetupHelper.createProductForBrand(brandToken = internalBrand.token)

        val response = fetch(productTokens = setOf(internalBrandProduct.token), brandTokens = setOf(internalBrand.token))

        assertThat(response.productsByToken).isEmpty()
        assertThat(response.brandsByToken).isEmpty()
        assertThat(response.hiddenOrUnknownProductTokens).containsExactly(internalBrandProduct.token.id)
        assertThat(response.hiddenOrUnknownBrandTokens).containsExactly(internalBrand.token.id)
    }

    @Test
    fun `returns requested brands without products`() {
        val brand = testSetupHelper.createBrand(name = "Brand Co")

        val response = fetch(brandTokens = setOf(brand.token))

        assertThat(response.productsByToken).isEmpty()
        assertThat(response.brandsByToken.getValue(brand.token.id).name).isEqualTo("Brand Co")
    }

    @Test
    fun `selects the deepest category path for the product taxonomy type`() {
        serviceEventFixture.createCategoryTreeNode(pathIdentifier = "home")
        serviceEventFixture.createCategoryTreeNode(pathIdentifier = "home|kitchen")
        serviceEventFixture.createCategoryTreeNode(pathIdentifier = "gifts")
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            pathIdentifiers = listOf("home", "home|kitchen", "gifts"),
            taxonomyType = "Mugs",
        )
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, taxonomyType = "Mugs")

        val response = fetch(productTokens = setOf(product.token))

        assertThat(response.productsByToken.getValue(product.token.id).categoryPathIdentifier)
            .isEqualTo("home|kitchen")
    }

    @Test
    fun `rejects a retailer that is not replicated`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        assertThatThrownBy {
            fetch(productTokens = setOf(product.token), retailerToken = Token.generate<RETAILER>())
        }.isNotFound()
        assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric)
            .withLabels(
                RetailerAssistantProductsAndBrandsFailureMetric.Labels.FAILING_NODE withValue
                    RetailerAssistantFailingNodeResolver.RETAILER_NOT_FOUND_NODE,
                RetailerAssistantProductsAndBrandsFailureMetric.Labels.REASON withValue
                    RetailerAssistantProductsAndBrandsFailureMetric.Reason.RETAILER_NOT_FOUND,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `returns retailer-facing brand fields and first-order product fields`() {
        val brand = testSetupHelper.createBrand(
            brandTags = setOf(
                BrandTag(tagDefinition = BrandTag.TagDefinition.BLACK_OWNED),
                BrandTag(tagDefinition = BrandTag.TagDefinition.WOMEN_OWNED),
                BrandTag(tagDefinition = BrandTag.TagDefinition.SMALL_BATCH),
            ),
            isCurrentlyTopShop = true,
            madeInCountry = Country.FRA,
        )
        testSetupHelper.updateBrand(brand.token) { it.copy(url = "https://brand.example", acceptsReturns = true) }
        val reviewCountByRating = mapOf(1L to 1L, 2L to 0L, 3L to 1L, 4L to 2L, 5L to 3L)
        testSetupHelper.createBrandReviewSummary(
            brandToken = brand.token,
            totalReviews = 7,
            overallRating = 4.5f,
            reviewCountByRating = reviewCountByRating,
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val response = fetch(productTokens = setOf(product.token))

        with(response.productsByToken.getValue(product.token.id)) {
            assertThat(freeReturnsOnFirstOrder).isTrue()
            assertThat(deliveryEstimate!!.estimatedGetByDateRange).isNotNull()
        }
        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(url).isEqualTo("https://brand.example")
            assertThat(acceptsReturns).isTrue()
            assertThat(isTopShop).isTrue()
            assertThat(madeInCountry).isEqualTo(ISO3166Alpha3.FRA)
            assertThat(brandTags).containsExactly(
                BrandTag.TagDefinition.SMALL_BATCH,
                BrandTag.TagDefinition.WOMEN_OWNED,
                BrandTag.TagDefinition.BLACK_OWNED,
            )
            assertThat(reviews).isEqualTo(
                RetailerAssistantBrand.Reviews(
                    brandOverallRating = 4.5f,
                    brandTotalReviews = 7,
                    brandReviewCountByRating = reviewCountByRating,
                ),
            )
            assertThat(firstOrderMinimumAmount).isEqualTo(usd(100_00L))
            assertThat(reorderMinimumAmount).isEqualTo(usd(50_00L))
            assertThat(minimumOrderAmount).isEqualTo(usd(100_00L))
            assertThat(faireSourceMinimumOrderAmount).isNull()
            assertThat(isFirstOrder).isTrue()
            assertThat(insiderBenefits).isNotNull()
            assertThat(shippingAndBenefits).isEqualTo(ShippingAndBenefits(freeShippingOffers = listOf()))
            assertThat(deliveryEstimate?.estimatedGetByDateRange).isNotNull()
            assertThat(deliveryEstimate?.shippingTimeDaysRange?.lowerBound).isNotNull()
            assertThat(deliveryEstimate?.shippingTimeDaysRange?.upperBound).isNotNull()
        }
    }

    @Test
    fun `uses the reorder minimum and drops first-order free returns once the retailer has ordered`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val orderedAt = DateTime(2026, 1, 1, 0, 0, DateTimeZone.UTC)
        val retailer = testSetupHelper.createRetailer(firstOrderAt = orderedAt, lastOrderAt = orderedAt)
        testSetupHelper.createBrandOrder(
            retailerToken = retailer.token,
            brandToken = brand.token,
            createdAt = orderedAt,
        )

        val response = fetch(productTokens = setOf(product.token), retailerToken = retailer.token)

        assertThat(response.productsByToken.getValue(product.token.id).freeReturnsOnFirstOrder).isFalse()
        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(isFirstOrder).isFalse()
            assertThat(minimumOrderAmount).isEqualTo(usd(50_00L))
        }
    }

    @Test
    fun `replaces the minimum order amount with the Faire Source minimum for eligible retailers`() {
        settingsMutator.writeConfiguration(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710) {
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
        val faireSourceBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val brand = testSetupHelper.createBrand()

        val response = fetch(brandTokens = setOf(faireSourceBrand.token, brand.token))

        with(response.brandsByToken.getValue(faireSourceBrand.token.id)) {
            assertThat(minimumOrderAmount).isNull()
            assertThat(faireSourceMinimumOrderAmount).isNotNull()
        }
        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(minimumOrderAmount).isEqualTo(usd(100_00L))
            assertThat(faireSourceMinimumOrderAmount).isNull()
        }
    }

    @Test
    fun `estimates delivery to the retailer's replicated default ship-to address`() {
        val retailerToken = Token.generate<RETAILER>()
        val shipToAddress = testSetupHelper.createAddress(postalCode = "10001")
        val owner = testSetupHelper.createUser(
            retailerToken = retailerToken,
            defaultShippingAddressToken = shipToAddress.token,
        )
        testSetupHelper.createRetailer(token = retailerToken, ownerTokens = listOf(owner.token), bestPostalCode = null)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val response = fetch(productTokens = setOf(product.token), retailerToken = retailerToken)

        assertThat(response.productsByToken.getValue(product.token.id).deliveryEstimate).isNotNull()
        with(response.brandsByToken.getValue(brand.token.id).deliveryEstimate!!) {
            assertThat(estimatedGetByDateRange).isNotNull()
            assertThat(shippingTimeDaysRange).isNotNull()
        }
    }

    @Test
    fun `returns free-shipping offers for a retailer with first-order free shipping`() {
        val retailer = testSetupHelper.createRetailer(firstOrderFreeShippingEnabled = true)
        val brand = testSetupHelper.createBrand()

        val response = fetch(brandTokens = setOf(brand.token), retailerToken = retailer.token)

        assertThat(response.brandsByToken.getValue(brand.token.id).shippingAndBenefits).isEqualTo(
            ShippingAndBenefits(
                freeShippingOffers = listOf(FreeShippingOffer(reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING)),
            ),
        )
    }

    @Test
    fun `dedups Insider free shipping against a competing brand promo without refetching Insider reasons`() {
        val retailer = testSetupHelper.createRetailer()
        membershipTestUtils.enrollInInsiderWithCompleteLatestMembership(
            retailer.token,
            MembershipEligibility.NAM_V3_1999,
        )
        val brand = testSetupHelper.createBrand()
        retailersServiceClient.setExpectedFreeShippingReason(
            retailerToken = retailer.token,
            brandToken = brand.token,
            reason = FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING,
        )
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(testSetupHelper.createBrandPromo(minimumAmount = usd(200_00L), freeShipping = true)),
        )

        val response = fetch(brandTokens = setOf(brand.token), retailerToken = retailer.token)

        assertThat(response.brandsByToken.getValue(brand.token.id).shippingAndBenefits).isEqualTo(
            ShippingAndBenefits(
                freeShippingOffers = listOf(
                    FreeShippingOffer(reason = FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
                ),
            ),
        )
        assertThat(retailersServiceClient.detailedFreeShippingReasonsLookupCount).isEqualTo(1)
    }

    @Test
    fun `leaves shipping and benefits unset when the free-shipping offers lookup fails`() {
        val retailer = testSetupHelper.createRetailer()
        membershipTestUtils.enrollInInsiderWithCompleteLatestMembership(
            retailer.token,
            MembershipEligibility.NAM_V3_1999,
        )
        retailersServiceClient.failDetailedFreeShippingReasonsLookups(
            IllegalStateException("retailers-web unavailable"),
        )
        val brand = testSetupHelper.createBrand()

        val response = fetch(brandTokens = setOf(brand.token), retailerToken = retailer.token)

        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(insiderBenefits).isNotNull()
            assertThat(shippingAndBenefits).isNull()
            assertThat(minimumOrderAmount).isEqualTo(usd(100_00L))
        }
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(
                RetailerAssistantLoaderUnavailableMetric.Labels.LOADER withValue
                    RetailerAssistantLoaderUnavailableMetric.Loader.INSIDER_FREE_SHIPPING_REASONS,
                RetailerAssistantLoaderUnavailableMetric.Labels.REASON withValue
                    RetailerAssistantLoaderUnavailableMetric.Reason.FAILURE,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `leaves Insider benefits and shipping and benefits unset when the Insider benefits lookup fails`() {
        val retailer = testSetupHelper.createRetailer()
        membershipTestUtils.enrollInInsiderWithCompleteLatestMembership(
            retailer.token,
            MembershipEligibility.NAM_V3_1999,
        )
        retailersServiceClient.failInsiderBenefitsLookups(IllegalStateException("retailers-web unavailable"))
        val brand = testSetupHelper.createBrand()

        val response = fetch(brandTokens = setOf(brand.token), retailerToken = retailer.token)

        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(insiderBenefits).isNull()
            assertThat(shippingAndBenefits).isNull()
            assertThat(minimumOrderAmount).isEqualTo(usd(100_00L))
        }
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(
                RetailerAssistantLoaderUnavailableMetric.Labels.LOADER withValue
                    RetailerAssistantLoaderUnavailableMetric.Loader.INSIDER_BENEFITS,
                RetailerAssistantLoaderUnavailableMetric.Labels.REASON withValue
                    RetailerAssistantLoaderUnavailableMetric.Reason.FAILURE,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `caps returned options but counts and prices all of them`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            preorderable = true,
            createProductOption = false,
        )
        val soldOut = createOption(product.token, brand.token, "Option 0", 5_00L, 10_00L)
        testSetupHelper.setProductOptionAvailableQuantity(soldOut, InventoryQuantity.Quantity(0))
        val preorder = createOption(product.token, brand.token, "Option 1", 15_00L, 30_00L, PREORDER)
        testSetupHelper.setProductOptionAvailableQuantity(preorder, InventoryQuantity.Quantity(0))
        val regularInStock = createOption(product.token, brand.token, "Option 2", 20_00L, 40_00L)
        clock.advance(1, TimeUnit.SECONDS)
        for (index in 3..19) {
            createOption(product.token, brand.token, "Option $index", 20_00L, 40_00L)
        }
        clock.advance(1, TimeUnit.SECONDS)
        val cheapestBeyondCap = createOption(product.token, brand.token, "Option 20", 10_00L, 20_00L)
        testSetupHelper.createProductBrandPromo(productToken = product.token, brandToken = brand.token, discountBps = 20_00L)

        val allOos = testSetupHelper.createProductForBrand(brandToken = brand.token, createProductOption = false)
        val onlySoldOut = createOption(allOos.token, brand.token, "Sold out", 8_00L, 16_00L)
        testSetupHelper.setProductOptionAvailableQuantity(onlySoldOut, InventoryQuantity.Quantity(0))

        val noOptionsResponse = fetch(productTokens = setOf(product.token, allOos.token), maxOptionsPerProduct = 0)
        val noOptions = noOptionsResponse.productsByToken.getValue(product.token.id)
        val maxOptions = fetch(productTokens = setOf(product.token), maxOptionsPerProduct = 20)
            .productsByToken.getValue(product.token.id)

        with(noOptions) {
            assertThat(options).isEmpty()
            assertThat(optionCount).isEqualTo(21L)
            assertThat(inStockOptionCount).isEqualTo(20L)
            assertThat(preorderableOptionCount).isEqualTo(1L)
            assertThat(wholesalePriceRange).isEqualTo(usdRange(5_00L, 20_00L))
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(4_00L, 16_00L))
            assertThat(inStockWholesalePriceRange).isEqualTo(usdRange(10_00L, 20_00L))
            assertThat(inStockWholesalePromoPriceRange).isEqualTo(usdRange(8_00L, 16_00L))
        }
        with(maxOptions) {
            assertThat(options).hasSize(20)
            assertThat(optionCount).isEqualTo(21L)
            assertThat(inStockWholesalePriceRange).isEqualTo(usdRange(10_00L, 20_00L))
            assertThat(inStockWholesalePromoPriceRange).isEqualTo(usdRange(8_00L, 16_00L))
            val byToken = options.associateBy { it.productOptionToken }
            assertThat(byToken).doesNotContainKey(cheapestBeyondCap.token.id)
            assertThat(byToken.getValue(soldOut.token.id).let { it.inStock to it.preorderable }).isEqualTo(false to false)
            assertThat(byToken.getValue(preorder.token.id).let { it.inStock to it.preorderable }).isEqualTo(true to true)
            assertThat(byToken.getValue(regularInStock.token.id).let { it.inStock to it.preorderable })
                .isEqualTo(true to false)
        }
        with(noOptionsResponse.productsByToken.getValue(allOos.token.id)) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(8_00L, 8_00L))
            assertThat(inStockWholesalePriceRange).isNull()
            assertThat(inStockWholesalePromoPriceRange).isNull()
        }
    }

    @Test
    fun `filters generic Details by displayOnProductPage while keeping dedicated sections and measurements`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, createProductOption = false)
        val measurements = Measurements(
            massUnit = MassUnit.OUNCES,
            weight = 2.4,
            distanceUnit = DistanceUnit.INCHES,
            length = 2.5,
            width = 2.3,
            height = 0.1,
        )
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Default",
        )
        testSetupHelper.updateProductOption(option.token) { event ->
            event.copy(version = event.version + 1, physicalMeasurements = measurements)
        }

        val hiddenDetails = testSetupHelper.createTaxonomyAttribute(
            name = "Hidden internal tag",
            type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
            displayOnProductPage = false,
        )
        val visibleDetails = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
            displayOnProductPage = true,
        )
        val material = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            uniqueAdminDisplayName = "home decor hard material",
            type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
            displayOnProductPage = false,
        )
        val ingredients = testSetupHelper.createTaxonomyAttribute(
            name = "Ingredients",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = false,
        )
        val diet = testSetupHelper.createTaxonomyAttribute(
            name = "Diet",
            uniqueAdminDisplayName = "diet",
            type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
            displayOnProductPage = false,
        )
        val shelfLife = testSetupHelper.createTaxonomyAttribute(
            name = "Shelf life",
            uniqueAdminDisplayName = "shelf life",
            type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
            displayOnProductPage = false,
        )
        val ecoFriendly = testSetupHelper.createTaxonomyAttribute(
            name = "Eco-friendly materials",
            uniqueAdminDisplayName = "product materials eco friendly",
            type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
            displayOnProductPage = false,
        )
        val lqDimensions = testSetupHelper.createTaxonomyAttribute(
            name = "Dimensions",
            uniqueAdminDisplayName = "lq dimensions",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = false,
        )
        val lqWeight = testSetupHelper.createTaxonomyAttribute(
            name = "Weight",
            uniqueAdminDisplayName = "lq weight",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = false,
        )
        assertThat(diet.slug).isEqualTo(FoodAndBeverageAttributeSlugs.DIET.id)
        assertThat(shelfLife.slug).isEqualTo(FoodAndBeverageAttributeSlugs.SHELF_LIFE.id)
        assertThat(ecoFriendly.slug).isIn(EcoFriendlyAttributeMapper.ecoFriendlyAttributeSlugs)

        settingsMutator.writeSingleValue(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS, listOf(material.slug))
        settingsMutator.writeSingleValue(INGREDIENTS_ATTRIBUTE_TOKEN, ingredients.token)
        settingsMutator.writeSingleValue(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG, lqDimensions.slug)
        settingsMutator.writeSingleValue(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG, lqWeight.slug)

        val hiddenValue = testSetupHelper.createTaxonomyAttributeValue(hiddenDetails.name, "Internal only")
        val blueValue = testSetupHelper.createTaxonomyAttributeValue(visibleDetails.name, "Blue")
        val ceramicValue = testSetupHelper.createTaxonomyAttributeValue(material.name, "Ceramic")
        val veganValue = testSetupHelper.createTaxonomyAttributeValue(diet.name, "Vegan")
        val shelfLifeValue = testSetupHelper.createTaxonomyAttributeValue(shelfLife.name, "12 months")
        val recycledValue = testSetupHelper.createTaxonomyAttributeValue(ecoFriendly.name, "Recycled")

        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = hiddenDetails.token,
            taxonomyAttributeValueToken = hiddenValue.token,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = visibleDetails.token,
            taxonomyAttributeValueToken = blueValue.token,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = material.token,
            taxonomyAttributeValueToken = ceramicValue.token,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = ingredients.token,
            strValue = "Organic shea butter",
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = diet.token,
            taxonomyAttributeValueToken = veganValue.token,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = shelfLife.token,
            taxonomyAttributeValueToken = shelfLifeValue.token,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = ecoFriendly.token,
            taxonomyAttributeValueToken = recycledValue.token,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = lqDimensions.token,
            strValue = "2.5 x 2.3 x 0.1 in",
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = lqWeight.token,
            strValue = "2.4 oz",
        )

        val returnedProduct = fetch(productTokens = setOf(product.token)).productsByToken.getValue(product.token.id)

        with(returnedProduct) {
            assertThat(attributes).containsExactly(
                ProductAttribute(name = "Color", values = listOf("Blue")),
                ProductAttribute(name = "Diet", values = listOf("Vegan")),
                ProductAttribute(name = "Dimensions", values = listOf("2.5 x 2.3 x 0.1 in")),
                ProductAttribute(name = "Eco-friendly materials", values = listOf("Recycled")),
                ProductAttribute(name = "Ingredients", values = listOf("Organic shea butter")),
                ProductAttribute(name = "Material", values = listOf("Ceramic")),
                ProductAttribute(name = "Shelf life", values = listOf("12 months")),
                ProductAttribute(name = "Weight", values = listOf("2.4 oz")),
            )
            assertThat(options.single().measurements).isEqualTo(measurements)
        }
    }

    @Test
    fun `enforces 3-class visibility contract across brand restrictions, product restrictions, and exclusivity without recording FD experiment`() {
        val onlineOnlyRetailer = testSetupHelper.createRetailer(
            isOnlineOnly = true,
            businessType = "ONLINE ONLY",
            country = Country.USA,
        )
        val onlineOnlyBannedBrand = testSetupHelper.createBrand(forbidsOnlineOnlyRetailers = true)
        val onlineOnlyBannedProduct = testSetupHelper.createProductForBrand(brandToken = onlineOnlyBannedBrand.token)

        val onlineOnlyResponse = fetch(
            productTokens = setOf(onlineOnlyBannedProduct.token),
            brandTokens = setOf(onlineOnlyBannedBrand.token),
            retailerToken = onlineOnlyRetailer.token,
        )
        with(onlineOnlyResponse) {
            assertThat(productsByToken).isEmpty()
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(onlineOnlyBannedProduct.token.id)
            assertThat(hiddenOrUnknownBrandTokens).containsExactly(onlineOnlyBannedBrand.token.id)
        }

        val brickAndMortarRetailer = testSetupHelper.createRetailer(
            isOnlineOnly = false,
            country = Country.USA,
            bestPostalCode = "94107",
        )
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        val alcoholTaxonomyType = testSetupHelper.createTaxonomyType(name = "Wine")
        settingsMutator.writeSingleValue(ALCOHOL_TAXONOMY_TYPE_TOKENS, setOf(alcoholTaxonomyType.token))
        settingsMutator.writeSingleValue(ALCOHOL_ENABLED_COUNTRIES, setOf(Country.GBR))

        val visibleBrand = testSetupHelper.createBrand()
        val visibleProduct = testSetupHelper.createProductForBrand(brandToken = visibleBrand.token)

        val zipBlockedBrand = testSetupHelper.createBrand()
        testSetupHelper.createProtectedZipCode(zipCode = "94107", brandToken = zipBlockedBrand.token)

        val zipBlockedVisibleProduct = testSetupHelper.createProductForBrand(brandToken = zipBlockedBrand.token)
        val alcoholProduct = testSetupHelper.createProductForBrand(
            brandToken = zipBlockedBrand.token,
            taxonomyType = alcoholTaxonomyType.name,
        )
        val geoRestrictedProduct = testSetupHelper.createProductForBrand(brandToken = zipBlockedBrand.token)
        serviceEventFixture.createProductGeoRestriction(
            productToken = geoRestrictedProduct.token,
            brandToken = zipBlockedBrand.token,
            country = Country.USA,
        )

        val faireDirectGeoRestrictedBrand = testSetupHelper.createBrand(
            restrictedGeoConstraints = listOf(USA_GEOCONSTRAINT),
        )
        testSetupHelper.createBrandRelationship(
            brandToken = faireDirectGeoRestrictedBrand.token,
            retailerToken = brickAndMortarRetailer.token,
            reason = BrandRelationship.Reason.ELEVATE,
            confirmedAt = DateTime(2026, 1, 1, 0, 0, DateTimeZone.UTC),
        )
        settingAssignmentRecorder.reset()

        val response = fetch(
            productTokens = linkedSetOf(
                visibleProduct.token,
                zipBlockedVisibleProduct.token,
                alcoholProduct.token,
                geoRestrictedProduct.token,
            ),
            brandTokens = linkedSetOf(
                visibleBrand.token,
                zipBlockedBrand.token,
                faireDirectGeoRestrictedBrand.token,
            ),
            retailerToken = brickAndMortarRetailer.token,
        )

        with(response) {
            assertThat(productsByToken)
                .containsOnlyKeys(visibleProduct.token.id, zipBlockedVisibleProduct.token.id)
            assertThat(hiddenOrUnknownProductTokens)
                .containsExactly(alcoholProduct.token.id, geoRestrictedProduct.token.id)
            assertThat(brandsByToken)
                .containsOnlyKeys(visibleBrand.token.id, zipBlockedBrand.token.id)
            assertThat(hiddenOrUnknownBrandTokens)
                .containsExactly(faireDirectGeoRestrictedBrand.token.id)
            assertThat(brandsByToken.getValue(visibleBrand.token.id).exclusivity)
                .isEqualTo(RetailerAssistantBrand.Exclusivity(blockingState = null))
            assertThat(brandsByToken.getValue(zipBlockedBrand.token.id).exclusivity).isEqualTo(
                RetailerAssistantBrand.Exclusivity(
                    blockingState = ExclusivityAvailabilityState.State.ZIPCODE_BLOCKED,
                ),
            )
        }
        settingAssignmentRecorder.assertNoAssignments(ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126)
    }

    @Test
    fun `drops category-restricted, overlapping brand-and-product-restricted, and inactive-brand products while keeping unrestricted products`() {
        val retailer = testSetupHelper.createRetailer(country = Country.USA)
        val restrictedTaxonomyType = testSetupHelper.createTaxonomyType(name = "Restricted Tea")
        taxonomyRestrictionFixtures.uploadTaxonomyRestrictions(
            taxonomyRestrictionFixtures.createHardTaxonomyRestrictionRule(
                country = Country.USA,
                taxonomyTypeToken = restrictedTaxonomyType.token,
            ),
        )

        val internationalBrand = testSetupHelper.createBrand(shipsFromCountry = Country.FRA)
        val categoryRestrictedProduct = testSetupHelper.createProductForBrand(
            brandToken = internationalBrand.token,
            taxonomyType = restrictedTaxonomyType.name,
        )
        val unrestrictedProduct = testSetupHelper.createProductForBrand(brandToken = internationalBrand.token)

        val restrictedBrand = testSetupHelper.createBrand(restrictedGeoConstraints = listOf(USA_GEOCONSTRAINT))
        val overlappingRestrictedProduct = testSetupHelper.createProductForBrand(brandToken = restrictedBrand.token)
        serviceEventFixture.createProductGeoRestriction(
            productToken = overlappingRestrictedProduct.token,
            brandToken = restrictedBrand.token,
            country = Country.USA,
        )
        val brandOnlyRestrictedProduct = testSetupHelper.createProductForBrand(brandToken = restrictedBrand.token)

        val inactiveBrand = testSetupHelper.createBrand(active = false)
        val inactiveBrandProduct = testSetupHelper.createProductForBrand(brandToken = inactiveBrand.token)
        settingAssignmentRecorder.reset()

        val response = fetch(
            productTokens = linkedSetOf(
                unrestrictedProduct.token,
                categoryRestrictedProduct.token,
                overlappingRestrictedProduct.token,
                brandOnlyRestrictedProduct.token,
                inactiveBrandProduct.token,
            ),
            brandTokens = linkedSetOf(restrictedBrand.token, inactiveBrand.token),
            retailerToken = retailer.token,
        )

        with(response) {
            assertThat(productsByToken).containsOnlyKeys(unrestrictedProduct.token.id)
            assertThat(hiddenOrUnknownProductTokens).containsExactly(
                categoryRestrictedProduct.token.id,
                overlappingRestrictedProduct.token.id,
                brandOnlyRestrictedProduct.token.id,
                inactiveBrandProduct.token.id,
            )
            assertThat(brandsByToken).containsOnlyKeys(internationalBrand.token.id)
            assertThat(hiddenOrUnknownBrandTokens).containsExactly(restrictedBrand.token.id, inactiveBrand.token.id)
        }
        settingAssignmentRecorder.assertNoAssignments(ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126)
    }

    @Test
    fun `omits unrequested parent brand when all of its requested products are dropped by product restrictions`() {
        val retailer = testSetupHelper.createRetailer(country = Country.USA)
        val parentBrand = testSetupHelper.createBrand()
        val geoRestrictedProduct = testSetupHelper.createProductForBrand(brandToken = parentBrand.token)
        serviceEventFixture.createProductGeoRestriction(
            productToken = geoRestrictedProduct.token,
            brandToken = parentBrand.token,
            country = Country.USA,
        )

        val productOnlyResponse = fetch(
            productTokens = setOf(geoRestrictedProduct.token),
            retailerToken = retailer.token,
        )
        with(productOnlyResponse) {
            assertThat(productsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(geoRestrictedProduct.token.id)
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }

        val withExplicitBrandResponse = fetch(
            productTokens = setOf(geoRestrictedProduct.token),
            brandTokens = setOf(parentBrand.token),
            retailerToken = retailer.token,
        )
        with(withExplicitBrandResponse) {
            assertThat(productsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(geoRestrictedProduct.token.id)
            assertThat(brandsByToken).containsOnlyKeys(parentBrand.token.id)
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
    }

    @Test
    fun `drops brand and its products when both non-dismissible brand restriction and exclusivity block apply`() {
        val retailer = testSetupHelper.createRetailer(
            isOnlineOnly = false,
            country = Country.USA,
            bestPostalCode = "94107",
        )
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        val regionAndZipBlockedBrand = testSetupHelper.createBrand(
            restrictedGeoConstraints = listOf(USA_GEOCONSTRAINT),
        )
        testSetupHelper.createProtectedZipCode(zipCode = "94107", brandToken = regionAndZipBlockedBrand.token)
        val product = testSetupHelper.createProductForBrand(brandToken = regionAndZipBlockedBrand.token)

        val response = fetch(
            productTokens = setOf(product.token),
            brandTokens = setOf(regionAndZipBlockedBrand.token),
            retailerToken = retailer.token,
        )

        with(response) {
            assertThat(productsByToken).isEmpty()
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(product.token.id)
            assertThat(hiddenOrUnknownBrandTokens).containsExactly(regionAndZipBlockedBrand.token.id)
        }
    }

    @Test
    fun `drops FaireEmployeeBrand for non-employee and unconfirmed employee retailers and keeps it for confirmed Faire employee`() {
        val employeeBrand = testSetupHelper.createBrand(
            restrictedGeoConstraints = listOf(FAIRE_EMPLOYEE_BRAND_GEOCONSTRAINT),
        )
        val employeeProduct = testSetupHelper.createProductForBrand(brandToken = employeeBrand.token)

        val regularRetailer = testSetupHelper.createRetailer(country = Country.USA, identityConfirmed = true)
        val regularResponse = fetch(
            productTokens = setOf(employeeProduct.token),
            brandTokens = setOf(employeeBrand.token),
            retailerToken = regularRetailer.token,
        )
        with(regularResponse) {
            assertThat(productsByToken).isEmpty()
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(employeeProduct.token.id)
            assertThat(hiddenOrUnknownBrandTokens).containsExactly(employeeBrand.token.id)
        }

        val unconfirmedEmployeeRetailer = testSetupHelper.createRetailer(
            country = Country.USA,
            identityConfirmed = false,
        )
        testSetupHelper.updateRetailer(unconfirmedEmployeeRetailer.token) {
            it.copy(emailAddress = EmailAddress.parse("unconfirmed+employee@faire.com")!!)
        }
        val unconfirmedResponse = fetch(
            productTokens = setOf(employeeProduct.token),
            brandTokens = setOf(employeeBrand.token),
            retailerToken = unconfirmedEmployeeRetailer.token,
        )
        with(unconfirmedResponse) {
            assertThat(productsByToken).isEmpty()
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(employeeProduct.token.id)
            assertThat(hiddenOrUnknownBrandTokens).containsExactly(employeeBrand.token.id)
        }

        val confirmedEmployeeRetailer = testSetupHelper.createRetailer(
            country = Country.USA,
            identityConfirmed = true,
        )
        testSetupHelper.updateRetailer(confirmedEmployeeRetailer.token) {
            it.copy(emailAddress = EmailAddress.parse("jane.doe+employee@faire.com")!!)
        }
        val confirmedResponse = fetch(
            productTokens = setOf(employeeProduct.token),
            brandTokens = setOf(employeeBrand.token),
            retailerToken = confirmedEmployeeRetailer.token,
        )
        with(confirmedResponse) {
            assertThat(productsByToken).containsOnlyKeys(employeeProduct.token.id)
            assertThat(brandsByToken).containsOnlyKeys(employeeBrand.token.id)
            assertThat(hiddenOrUnknownProductTokens).isEmpty()
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
    }

    @Test
    fun `leaves exclusivity unset when retailer has not been replicated to layout database`() {
        val unreplicatedRetailerToken = Token.generate<RETAILER>()
        val brand = testSetupHelper.createBrand()
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        val sessionData = sessionDataProvider.set(
            user = BasicUser(token = Token.generate<USER>().id),
            retailerToken = unreplicatedRetailerToken,
        )
        val sessionInfo = RetailerSessionInfo(
            retailerToken = unreplicatedRetailerToken,
            name = "Unreplicated Retailer",
            country = Country.USA,
            bestAddressCountry = Country.USA,
            bestAddressState = null,
            bestAddressPostalCode = "94107",
            shippingCountry = Country.USA,
            firstOrderAt = null,
            lastOrderAt = null,
            firstOrderFreeShippingEnabled = null,
            stateForInsider = null,
            latestMembershipVersion = null,
            latestMembershipState = null,
            latestMembershipFreeShippingAll = false,
            hasActiveMembership = false,
            identityConfirmed = true,
            emailAddress = null,
            currency = CurrencyUnit.USD,
            retailerCreatedAt = null,
            blacklisted = false,
            isOnlineOnly = false,
            isSocialSeller = false,
            ownerUserToken = null,
            activeCartToken = null,
            bestAddressLatLong = null,
            isReseller = false,
            businessType = null,
            bankrupted = false,
            blockedFromExclusivity = false,
            bestAddressH3Index = null,
            shippingStateOrProvince = null,
            shippingCity = null,
        )

        val response = inActionScope(sessionData, sessionInfo = sessionInfo) {
            service.batchFetch(
                request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                    brandTokens = listOf(brand.token.id),
                ),
                retailerToken = unreplicatedRetailerToken,
            )
        }

        assertThat(response.brandsByToken.getValue(brand.token.id).exclusivity).isNull()
        assertThatMetric(ExclusivityAreaBlockUnresolvedMetric).hasCountOf(1)
    }

    @Test
    fun `enforces Class 3 brand and product restrictions identically when includeBrands is false`() {
        val retailer = testSetupHelper.createRetailer(
            isOnlineOnly = false,
            country = Country.USA,
            bestPostalCode = "94107",
            identityConfirmed = true,
        )
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        val alcoholTaxonomyType = testSetupHelper.createTaxonomyType(name = "Wine")
        settingsMutator.writeSingleValue(ALCOHOL_TAXONOMY_TYPE_TOKENS, setOf(alcoholTaxonomyType.token))
        settingsMutator.writeSingleValue(ALCOHOL_ENABLED_COUNTRIES, setOf(Country.GBR))

        val visibleBrand = testSetupHelper.createBrand()
        val visibleProduct = testSetupHelper.createProductForBrand(brandToken = visibleBrand.token)

        val zipBlockedBrand = testSetupHelper.createBrand()
        testSetupHelper.createProtectedZipCode(zipCode = "94107", brandToken = zipBlockedBrand.token)
        val zipBlockedVisibleProduct = testSetupHelper.createProductForBrand(brandToken = zipBlockedBrand.token)
        val alcoholProduct = testSetupHelper.createProductForBrand(
            brandToken = zipBlockedBrand.token,
            taxonomyType = alcoholTaxonomyType.name,
        )
        val geoRestrictedProduct = testSetupHelper.createProductForBrand(brandToken = zipBlockedBrand.token)
        serviceEventFixture.createProductGeoRestriction(
            productToken = geoRestrictedProduct.token,
            brandToken = zipBlockedBrand.token,
            country = Country.USA,
        )

        val regionBannedBrand = testSetupHelper.createBrand(restrictedGeoConstraints = listOf(USA_GEOCONSTRAINT))
        val regionBannedProduct = testSetupHelper.createProductForBrand(brandToken = regionBannedBrand.token)

        val employeeBrand = testSetupHelper.createBrand(
            restrictedGeoConstraints = listOf(FAIRE_EMPLOYEE_BRAND_GEOCONSTRAINT),
        )
        val employeeProduct = testSetupHelper.createProductForBrand(brandToken = employeeBrand.token)

        val inactiveBrand = testSetupHelper.createBrand(active = false)
        val inactiveBrandProduct = testSetupHelper.createProductForBrand(brandToken = inactiveBrand.token)

        val internalBrand = testSetupHelper.createBrand(isInternal = true)
        val internalBrandProduct = testSetupHelper.createProductForBrand(brandToken = internalBrand.token)

        val productTokens = linkedSetOf(
            visibleProduct.token,
            zipBlockedVisibleProduct.token,
            alcoholProduct.token,
            geoRestrictedProduct.token,
            regionBannedProduct.token,
            employeeProduct.token,
            inactiveBrandProduct.token,
            internalBrandProduct.token,
        )
        val defaultResponse = fetch(productTokens = productTokens, retailerToken = retailer.token)
        settingAssignmentRecorder.reset()

        val response = fetch(
            productTokens = productTokens,
            includeBrands = false,
            retailerToken = retailer.token,
        )

        with(response) {
            assertThat(productsByToken).isEqualTo(defaultResponse.productsByToken)
            assertThat(productsByToken)
                .containsOnlyKeys(visibleProduct.token.id, zipBlockedVisibleProduct.token.id)
            assertThat(hiddenOrUnknownProductTokens).containsExactly(
                alcoholProduct.token.id,
                geoRestrictedProduct.token.id,
                regionBannedProduct.token.id,
                employeeProduct.token.id,
                inactiveBrandProduct.token.id,
                internalBrandProduct.token.id,
            )
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
        settingAssignmentRecorder.assertNoAssignments(ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126)
    }

    private fun fetch(
        productTokens: Set<Token<PRODUCT>> = setOf(),
        brandTokens: Set<Token<BRAND>> = setOf(),
        maxOptionsPerProduct: Int? = null,
        includeBrands: Boolean? = null,
        retailerToken: Token<RETAILER> = testSetupHelper.createRetailer().token,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        val sessionData = sessionDataProvider.set(
            user = BasicUser(token = Token.generate<USER>().id),
            retailerToken = retailerToken,
        )
        return inActionScope(sessionData) {
            service.batchFetch(
                request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                    productTokens = productTokens.map { it.id },
                    brandTokens = brandTokens.map { it.id },
                    maxOptionsPerProduct = maxOptionsPerProduct,
                    includeBrands = includeBrands,
                ),
                retailerToken = retailerToken,
            )
        }
    }

    private fun createOption(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        name: String,
        wholesaleCents: Long,
        retailCents: Long,
        orderabilityType: OrderabilityType = IMMEDIATE,
    ): ProductOptionEvent {
        return testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
            optionName = name,
            orderabilityType = orderabilityType,
            usdOptionWholesalePriceCents = wholesaleCents,
            usdOptionRetailPriceCents = retailCents,
        )
    }

    private fun <T> inActionScope(
        sessionData: SessionData,
        sessionInfo: CurrentSessionInfo? = null,
        block: () -> T,
    ): T {
        val seedData = mapOf(
            keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
            seedMapEntry(Optional.empty<Action>()),
            seedMapEntry(Optional.of(sessionData)),
            seedMapEntry(Optional.empty<HttpServletRequest>()),
        ) + listOfNotNull(sessionInfo?.let { seedMapEntry(Optional.of<CurrentSessionInfo>(it)) })
        return actionScope.create(seedData).inScope { block() }
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")

    private fun usdRange(lowerCents: Long, upperCents: Long): MoneyRange {
        return MoneyRange(lowerBound = usd(lowerCents), upperBound = usd(upperCents))
    }
}
