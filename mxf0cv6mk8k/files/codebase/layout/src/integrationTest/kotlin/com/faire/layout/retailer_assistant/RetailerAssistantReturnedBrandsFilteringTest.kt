package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand.BrandMinimums
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.LayoutBrandPromoCollectionFetcherDataLoader
import com.faire.brand.promos.LayoutFaireFundedPromoServiceDataLoader
import com.faire.brand.restrictions.CoreBrandRestrictionsSettings.ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126
import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.brand.reviews.LayoutBrandReviewSummaryFetcher
import com.faire.catalogs.products.createProductGeoRestriction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.exclusivity.CoreRadiusCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.brands.LayoutBrandMinimumsDataLoader
import com.faire.layout.shipments.LayoutBrandShippingZoneFetcher
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.MoneyRange
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Retailer
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.retailers.GetDetailedFreeShippingReasonsInfoRequest
import com.faire.proto.retailers.GetDetailedFreeShippingReasonsInfoResponse
import com.faire.proto.retailers.GetInsiderBenefitsRequest
import com.faire.proto.retailers.GetInsiderBenefitsResponse
import com.faire.proto.retailers.RetailersServiceClient
import com.faire.retailers.client.FakeRetailersServiceClient
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insider.RealCoreInsiderMembershipStateService
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipping.proto.ShippingCostEstimateAddress
import com.google.inject.util.Modules
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.inject.ReusableTestModule
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.servlet.http.HttpServletRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantReturnedBrandsFilteringTest {
    @MiskTestModule
    val module = TestModule()

    class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<BrandMinimums.DataLoader>().to<RecordingBrandMinimumsDataLoader>()
                            bind<BrandReviewSummaryFetcher>().to<RecordingBrandReviewSummaryFetcher>()
                            bind<BrandShippingZoneFetcher>().to<RecordingBrandShippingZoneFetcher>()
                            bind<BrandPromoCollectionFetcher.DataLoader>().to<RecordingBrandPromoCollectionDataLoader>()
                            bind<FaireFundedPromoService.DataLoader>().to<RecordingFaireFundedPromoDataLoader>()
                            bind<RetailersServiceClient>().to<RecordingRetailersServiceClient>()
                            bind<ExclusivityAreaBlockCalculator>().to<RecordingExclusivityAreaBlockCalculator>()
                            bind<CoreInsiderMembershipStateService>().to<RecordingCoreInsiderMembershipStateService>()
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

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
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var brandMinimumsDataLoader: RecordingBrandMinimumsDataLoader

    @Inject
    private lateinit var brandReviewSummaryFetcher: RecordingBrandReviewSummaryFetcher

    @Inject
    private lateinit var brandShippingZoneFetcher: RecordingBrandShippingZoneFetcher

    @Inject
    private lateinit var brandPromoCollectionDataLoader: RecordingBrandPromoCollectionDataLoader

    @Inject
    private lateinit var faireFundedPromoDataLoader: RecordingFaireFundedPromoDataLoader

    @Inject
    private lateinit var retailersServiceClient: RecordingRetailersServiceClient

    @Inject
    private lateinit var exclusivityAreaBlockCalculator: RecordingExclusivityAreaBlockCalculator

    @Inject
    private lateinit var insiderMembershipStateService: RecordingCoreInsiderMembershipStateService

    @Test
    fun `skips brand-level loaders for hidden product brands while running them for visible and requested brands`() {
        enableFaireSourceExperiment()
        val retailerToken = createInsiderRetailer()
        val draftHiddenBrand = testSetupHelper.createBrand()
        val draftProduct = testSetupHelper.createProductForBrand(
            brandToken = draftHiddenBrand.token,
            lifecycleState = DRAFT,
        )
        val noOptionsHiddenBrand = testSetupHelper.createBrand()
        val noOptionsProduct = testSetupHelper.createProductForBrand(
            brandToken = noOptionsHiddenBrand.token,
            createProductOption = false,
        )
        val visibleBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val visibleProduct = testSetupHelper.createProductForBrand(brandToken = visibleBrand.token)
        val explicitlyRequestedBrand = testSetupHelper.createBrand()
        settingAssignmentRecorder.reset()

        val response = fetch(
            retailerToken = retailerToken,
            productTokens = linkedSetOf(draftProduct.token, noOptionsProduct.token, visibleProduct.token),
            brandTokens = setOf(explicitlyRequestedBrand.token),
        )

        with(response) {
            assertThat(productsByToken).containsOnlyKeys(visibleProduct.token.id)
            assertThat(brandsByToken).containsOnlyKeys(visibleBrand.token.id, explicitlyRequestedBrand.token.id)
            assertThat(hiddenOrUnknownProductTokens).containsExactly(draftProduct.token.id, noOptionsProduct.token.id)
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
        assertThat(brandMinimumsDataLoader.callCount).isGreaterThan(0)
        settingAssignmentRecorder.assertAssignments(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710)
        assertThat(brandReviewSummaryFetcher.requestedBrandTokens)
            .containsExactlyInAnyOrder(visibleBrand.token, explicitlyRequestedBrand.token)
        assertThat(retailersServiceClient.insiderBenefitsBrandTokens)
            .containsExactlyInAnyOrder(visibleBrand.token, explicitlyRequestedBrand.token)
        assertThat(retailersServiceClient.detailedFreeShippingReasonsBrandTokens)
            .containsExactlyInAnyOrder(visibleBrand.token, explicitlyRequestedBrand.token)
        assertThat(brandPromoCollectionDataLoader.requestedBrandTokens)
            .containsExactlyInAnyOrder(visibleBrand.token, explicitlyRequestedBrand.token)
        assertThat(faireFundedPromoDataLoader.requestedBrandTokens)
            .containsExactlyInAnyOrder(visibleBrand.token, explicitlyRequestedBrand.token)
        assertThat(brandShippingZoneFetcher.requestedBrandTokens)
            .containsExactlyInAnyOrder(visibleBrand.token, explicitlyRequestedBrand.token)
    }

    @Test
    fun `skips all brand-level loaders and experiment exposures when every requested product is hidden`() {
        enableFaireSourceExperiment()
        val retailerToken = createInsiderRetailer()
        val draftHiddenBrand = testSetupHelper.createBrand()
        val draftProduct = testSetupHelper.createProductForBrand(
            brandToken = draftHiddenBrand.token,
            lifecycleState = DRAFT,
        )
        val noOptionsHiddenBrand = testSetupHelper.createBrand()
        val noOptionsProduct = testSetupHelper.createProductForBrand(
            brandToken = noOptionsHiddenBrand.token,
            createProductOption = false,
        )
        settingAssignmentRecorder.reset()

        val response = fetch(
            retailerToken = retailerToken,
            productTokens = linkedSetOf(draftProduct.token, noOptionsProduct.token),
        )

        with(response) {
            assertThat(productsByToken).isEmpty()
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(draftProduct.token.id, noOptionsProduct.token.id)
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
        assertThat(brandMinimumsDataLoader.callCount).isEqualTo(0)
        settingAssignmentRecorder.assertNoAssignments(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710)
        assertThat(brandReviewSummaryFetcher.requestedBrandTokens).isEmpty()
        assertThat(retailersServiceClient.insiderBenefitsBrandTokens).isEmpty()
        assertThat(retailersServiceClient.detailedFreeShippingReasonsBrandTokens).isEmpty()
        assertThat(brandPromoCollectionDataLoader.requestedBrandTokens).isEmpty()
        assertThat(faireFundedPromoDataLoader.requestedBrandTokens).isEmpty()
        assertThat(brandShippingZoneFetcher.requestedBrandTokens).isEmpty()
    }

    @Test
    fun `skips all brand-level loaders and experiment exposures when requested items are dropped by restrictions`() {
        enableFaireSourceExperiment()
        val retailerToken = createInsiderRetailer()
        val regionBannedBrand = testSetupHelper.createBrand(
            restrictedGeoConstraints = listOf(USA_GEOCONSTRAINT),
        )
        val regionBannedBrandProduct = testSetupHelper.createProductForBrand(brandToken = regionBannedBrand.token)
        val overlappingRestrictedProduct = testSetupHelper.createProductForBrand(brandToken = regionBannedBrand.token)
        serviceEventFixture.createProductGeoRestriction(
            productToken = overlappingRestrictedProduct.token,
            brandToken = regionBannedBrand.token,
            country = Country.USA,
        )
        val unrequestedProductBrand = testSetupHelper.createBrand()
        val geoRestrictedProduct = testSetupHelper.createProductForBrand(brandToken = unrequestedProductBrand.token)
        serviceEventFixture.createProductGeoRestriction(
            productToken = geoRestrictedProduct.token,
            brandToken = unrequestedProductBrand.token,
            country = Country.USA,
        )
        val inactiveBrand = testSetupHelper.createBrand(active = false)
        val inactiveBrandProduct = testSetupHelper.createProductForBrand(brandToken = inactiveBrand.token)
        settingAssignmentRecorder.reset()

        val response = fetch(
            retailerToken = retailerToken,
            productTokens = linkedSetOf(
                regionBannedBrandProduct.token,
                overlappingRestrictedProduct.token,
                geoRestrictedProduct.token,
                inactiveBrandProduct.token,
            ),
            brandTokens = linkedSetOf(regionBannedBrand.token, inactiveBrand.token),
        )

        with(response) {
            assertThat(productsByToken).isEmpty()
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).containsExactly(
                regionBannedBrandProduct.token.id,
                overlappingRestrictedProduct.token.id,
                geoRestrictedProduct.token.id,
                inactiveBrandProduct.token.id,
            )
            assertThat(hiddenOrUnknownBrandTokens).containsExactly(regionBannedBrand.token.id, inactiveBrand.token.id)
        }
        assertThat(brandMinimumsDataLoader.callCount).isEqualTo(0)
        settingAssignmentRecorder.assertNoAssignments(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710)
        assertThat(brandReviewSummaryFetcher.requestedBrandTokens).isEmpty()
        assertThat(retailersServiceClient.insiderBenefitsBrandTokens).isEmpty()
        assertThat(retailersServiceClient.detailedFreeShippingReasonsBrandTokens).isEmpty()
        assertThat(brandPromoCollectionDataLoader.requestedBrandTokens).isEmpty()
        assertThat(faireFundedPromoDataLoader.requestedBrandTokens).isEmpty()
        assertThat(brandShippingZoneFetcher.requestedBrandTokens).isEmpty()
    }

    @Test
    fun `returns identical products with empty brands and runs zero brand-only loaders when includeBrands is false`() {
        enableFaireSourceExperiment()
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        val retailerToken = createInsiderRetailer()
        val brand = testSetupHelper.createBrand(
            name = "Brand Co",
            leadTimeDays = 5,
            lowerBoundLeadTimeDays = 6,
            upperBoundLeadTimeDays = 8,
        )
        testSetupHelper.createBrandReviewSummary(brandToken = brand.token, totalReviews = 4, overallRating = 4.8f)
        testSetupHelper.createProtectedZipCode(zipCode = "94107", brandToken = brand.token)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Stoneware mug",
            description = "Hand-thrown mug.",
            minOrderQuantity = 2L,
        )

        val baseline = fetch(
            retailerToken = retailerToken,
            productTokens = setOf(product.token),
        )
        assertThat(baseline.brandsByToken).containsOnlyKeys(brand.token.id)
        assertThat(exclusivityAreaBlockCalculator.callCount).isEqualTo(1)
        assertThat(insiderMembershipStateService.callCount).isEqualTo(1)
        assertThat(brandMinimumsDataLoader.callCount).isGreaterThan(0)
        assertThat(brandReviewSummaryFetcher.requestedBrandTokens).containsExactly(brand.token)

        resetRecorders()

        val response = fetch(
            retailerToken = retailerToken,
            productTokens = setOf(product.token),
            includeBrands = false,
        )

        with(response) {
            assertThat(productsByToken).isEqualTo(baseline.productsByToken)
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).isEmpty()
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
        with(response.productsByToken.getValue(product.token.id)) {
            assertThat(basic!!.brandName).isEqualTo("Brand Co")
            assertThat(freeReturnsOnFirstOrder).isTrue()
            assertThat(deliveryEstimate!!.estimatedGetByDateRange).isNotNull()
        }
        assertNoBrandLoadersRan()
    }

    @Test
    fun `combines includeBrands false and maxOptionsPerProduct 0 cleanly without brand-only loaders`() {
        enableFaireSourceExperiment()
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        val retailerToken = createInsiderRetailer()
        val createdAt = DateTime(2026, 6, 15, 12, 0, DateTimeZone.UTC)
        val brand = testSetupHelper.createBrand(
            name = "Brand Co",
            basedInCountry = Country.USA,
            shipsFromCountry = Country.CAN,
        )
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Ceramic vase",
            createdAt = createdAt,
            createProductOption = false,
        )
        val soldOut = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Small",
            usdOptionWholesalePriceCents = 10_00L,
            usdOptionRetailPriceCents = 20_00L,
        )
        testSetupHelper.setProductOptionAvailableQuantity(soldOut, InventoryQuantity.Quantity(0))
        val inStock = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Large",
            usdOptionWholesalePriceCents = 15_00L,
            usdOptionRetailPriceCents = 30_00L,
        )
        testSetupHelper.setProductOptionAvailableQuantity(inStock, InventoryQuantity.Quantity(5))
        resetRecorders()

        val response = fetch(
            retailerToken = retailerToken,
            productTokens = setOf(product.token),
            maxOptionsPerProduct = 0,
            includeBrands = false,
        )

        with(response) {
            assertThat(productsByToken).containsOnlyKeys(product.token.id)
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).isEmpty()
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
        val returnedProduct = response.productsByToken.getValue(product.token.id)
        with(returnedProduct.basic!!) {
            assertThat(brandName).isEqualTo("Brand Co")
            assertThat(createdAtMillis).isEqualTo(createdAt.millis)
            assertThat(brandBasedInCountry).isEqualTo(ISO3166Alpha3.USA)
            assertThat(brandShipsFromCountry).isEqualTo(ISO3166Alpha3.CAN)
        }
        with(returnedProduct) {
            assertThat(options).isEmpty()
            assertThat(optionCount).isEqualTo(2L)
            assertThat(inStockOptionCount).isEqualTo(1L)
            assertThat(wholesalePriceRange).isEqualTo(
                MoneyRange(
                    lowerBound = FaireMoney(amountCents = 10_00L, currency = "USD"),
                    upperBound = FaireMoney(amountCents = 15_00L, currency = "USD"),
                ),
            )
            assertThat(inStockWholesalePriceRange).isEqualTo(
                MoneyRange(
                    lowerBound = FaireMoney(amountCents = 15_00L, currency = "USD"),
                    upperBound = FaireMoney(amountCents = 15_00L, currency = "USD"),
                ),
            )
            assertThat(deliveryEstimate!!.estimatedGetByDateRange).isNotNull()
            assertThat(freeReturnsOnFirstOrder).isTrue()
        }
        assertNoBrandLoadersRan()
    }

    private fun resetRecorders() {
        settingAssignmentRecorder.reset()
        brandMinimumsDataLoader.reset()
        brandReviewSummaryFetcher.reset()
        brandShippingZoneFetcher.reset()
        brandPromoCollectionDataLoader.reset()
        faireFundedPromoDataLoader.reset()
        retailersServiceClient.reset()
        exclusivityAreaBlockCalculator.reset()
        insiderMembershipStateService.reset()
    }

    private fun assertNoBrandLoadersRan() {
        assertThat(brandMinimumsDataLoader.callCount).isEqualTo(0)
        assertThat(exclusivityAreaBlockCalculator.callCount).isEqualTo(0)
        assertThat(insiderMembershipStateService.callCount).isEqualTo(0)
        assertThat(brandReviewSummaryFetcher.requestedBrandTokens).isEmpty()
        assertThat(retailersServiceClient.insiderBenefitsBrandTokens).isEmpty()
        assertThat(retailersServiceClient.detailedFreeShippingReasonsBrandTokens).isEmpty()
        assertThat(brandPromoCollectionDataLoader.requestedBrandTokens).isEmpty()
        assertThat(faireFundedPromoDataLoader.requestedBrandTokens).isEmpty()
        assertThat(brandShippingZoneFetcher.requestedBrandTokens).isEmpty()
        settingAssignmentRecorder.assertNoAssignments(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710)
        settingAssignmentRecorder.assertNoAssignments(ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126)
        settingAssignmentRecorder.assertNoAssignments(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915)
    }

    private fun enableFaireSourceExperiment() {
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
    }

    private fun createInsiderRetailer(): Token<RETAILER> {
        val retailer = testSetupHelper.createRetailer(isOnlineOnly = false, bestPostalCode = "94107")
        membershipTestUtils.enrollInInsiderWithCompleteLatestMembership(
            retailer.token,
            MembershipEligibility.NAM_V3_1999,
        )
        return retailer.token
    }

    private fun fetch(
        retailerToken: Token<RETAILER>,
        productTokens: Set<Token<PRODUCT>> = setOf(),
        brandTokens: Set<Token<BRAND>> = setOf(),
        maxOptionsPerProduct: Int? = null,
        includeBrands: Boolean? = null,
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

    private fun <T> inActionScope(sessionData: SessionData, block: () -> T): T {
        return actionScope.create(
            mapOf(
                keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
                seedMapEntry(Optional.empty<HttpServletRequest>()),
            ),
        ).inScope { block() }
    }
}

@Singleton
internal class RecordingBrandMinimumsDataLoader @Inject constructor(
    private val delegate: LayoutBrandMinimumsDataLoader,
) : BrandMinimums.DataLoader by delegate, ResettableFake {
    private val invocations = AtomicInteger()

    val callCount: Int get() = invocations.get()

    override fun loadBrandsWhoUploadedRetailerAsAccount(retailerToken: Token<RETAILER>): List<Token<BRAND>> {
        invocations.incrementAndGet()
        return delegate.loadBrandsWhoUploadedRetailerAsAccount(retailerToken)
    }

    override fun reset() {
        invocations.set(0)
    }
}

@Singleton
internal class RecordingBrandReviewSummaryFetcher @Inject constructor(
    private val delegate: LayoutBrandReviewSummaryFetcher,
) : BrandReviewSummaryFetcher by delegate, ResettableFake {
    private val recordedBrandTokens = ConcurrentHashMap.newKeySet<Token<BRAND>>()

    val requestedBrandTokens: Set<Token<BRAND>> get() = recordedBrandTokens.toSet()

    override fun getBrandReviewSummaries(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, BrandReviewSummary> {
        recordedBrandTokens.addAll(brandTokens)
        return delegate.getBrandReviewSummaries(brandTokens)
    }

    override fun reset() {
        recordedBrandTokens.clear()
    }
}

@Singleton
internal class RecordingBrandShippingZoneFetcher @Inject constructor(
    private val delegate: LayoutBrandShippingZoneFetcher,
) : BrandShippingZoneFetcher by delegate, ResettableFake {
    private val recordedBrandTokens = ConcurrentHashMap.newKeySet<Token<BRAND>>()

    val requestedBrandTokens: Set<Token<BRAND>> get() = recordedBrandTokens.toSet()

    override fun fetchBrandShippingZones(
        brandTokens: Set<Token<BRAND>>,
        shippingAddress: ShippingCostEstimateAddress,
    ): Map<Token<BRAND>, BrandShippingZone> {
        recordedBrandTokens.addAll(brandTokens)
        return delegate.fetchBrandShippingZones(brandTokens, shippingAddress)
    }

    override fun reset() {
        recordedBrandTokens.clear()
    }
}

@Singleton
internal class RecordingBrandPromoCollectionDataLoader @Inject constructor(
    private val delegate: LayoutBrandPromoCollectionFetcherDataLoader,
) : BrandPromoCollectionFetcher.DataLoader by delegate, ResettableFake {
    private val recordedBrandTokens = ConcurrentHashMap.newKeySet<Token<BRAND>>()

    val requestedBrandTokens: Set<Token<BRAND>> get() = recordedBrandTokens.toSet()

    override fun getActivePromoCollectionsForBrands(
        types: Set<BrandPromoCollection.Type>,
        programs: Set<BrandPromoCollection.Program>,
        minimumEndAt: DateTime,
        brandTokens: Collection<Token<BRAND>>?,
    ): List<BrandPromoCollection> {
        if (brandTokens != null) {
            recordedBrandTokens.addAll(brandTokens)
        }
        return delegate.getActivePromoCollectionsForBrands(types, programs, minimumEndAt, brandTokens)
    }

    override fun reset() {
        recordedBrandTokens.clear()
    }
}

@Singleton
internal class RecordingFaireFundedPromoDataLoader @Inject constructor(
    private val delegate: LayoutFaireFundedPromoServiceDataLoader,
) : FaireFundedPromoService.DataLoader by delegate, ResettableFake {
    private val recordedBrandTokens = ConcurrentHashMap.newKeySet<Token<BRAND>>()

    val requestedBrandTokens: Set<Token<BRAND>> get() = recordedBrandTokens.toSet()

    override fun getBrands(brandTokens: Set<Token<BRAND>>): List<FaireFundedPromoService.FaireFundedPromoBrand> {
        recordedBrandTokens.addAll(brandTokens)
        return delegate.getBrands(brandTokens)
    }

    override fun reset() {
        recordedBrandTokens.clear()
    }
}

@Singleton
internal class RecordingRetailersServiceClient @Inject constructor(
    private val delegate: FakeRetailersServiceClient,
) : RetailersServiceClient by delegate, ResettableFake {
    private val recordedInsiderBenefitsBrandTokens = ConcurrentHashMap.newKeySet<Token<BRAND>>()
    private val recordedDetailedFreeShippingReasonsBrandTokens = ConcurrentHashMap.newKeySet<Token<BRAND>>()

    val insiderBenefitsBrandTokens: Set<Token<BRAND>> get() = recordedInsiderBenefitsBrandTokens.toSet()
    val detailedFreeShippingReasonsBrandTokens: Set<Token<BRAND>>
        get() = recordedDetailedFreeShippingReasonsBrandTokens.toSet()

    override fun GetInsiderBenefits(): GrpcCall<GetInsiderBenefitsRequest, GetInsiderBenefitsResponse> {
        return recordBrandTokensCall(
            delegateCall = delegate.GetInsiderBenefits(),
            target = recordedInsiderBenefitsBrandTokens,
            extractTokens = { it.brandTokens },
        )
    }

    override fun GetDetailedFreeShippingReasonsInfo(): GrpcCall<
        GetDetailedFreeShippingReasonsInfoRequest,
        GetDetailedFreeShippingReasonsInfoResponse,
        > {
        return recordBrandTokensCall(
            delegateCall = delegate.GetDetailedFreeShippingReasonsInfo(),
            target = recordedDetailedFreeShippingReasonsBrandTokens,
            extractTokens = { it.brandTokens },
        )
    }

    override fun reset() {
        recordedInsiderBenefitsBrandTokens.clear()
        recordedDetailedFreeShippingReasonsBrandTokens.clear()
    }
}

@Singleton
internal class RecordingExclusivityAreaBlockCalculator @Inject constructor(
    private val delegate: CoreRadiusCalculator,
) : ExclusivityAreaBlockCalculator by delegate, ResettableFake {
    private val invocations = AtomicInteger()

    val callCount: Int get() = invocations.get()

    override fun getBlockedBrandsForRetailer(retailerToken: Token<RETAILER>): BlockedBrands? {
        invocations.incrementAndGet()
        return delegate.getBlockedBrandsForRetailer(retailerToken)
    }

    override fun reset() {
        invocations.set(0)
    }
}

@Singleton
internal class RecordingCoreInsiderMembershipStateService @Inject constructor(
    private val delegate: RealCoreInsiderMembershipStateService,
) : CoreInsiderMembershipStateService by delegate, ResettableFake {
    private val invocations = AtomicInteger()

    val callCount: Int get() = invocations.get()

    override fun getInsiderMembershipStateForRetailer(retailer: Retailer): Retailer.InsiderMembershipState {
        invocations.incrementAndGet()
        return delegate.getInsiderMembershipStateForRetailer(retailer)
    }

    override fun reset() {
        invocations.set(0)
    }
}

private fun <REQ : Any, RESP : Any> recordBrandTokensCall(
    delegateCall: GrpcCall<REQ, RESP>,
    target: MutableSet<Token<BRAND>>,
    extractTokens: (REQ) -> List<String>,
): GrpcCall<REQ, RESP> {
    return object : GrpcCall<REQ, RESP> by delegateCall {
        override fun executeBlocking(request: REQ): RESP {
            target.addAll(extractTokens(request).map { it.toToken<BRAND>() })
            return delegateCall.executeBlocking(request)
        }

        override suspend fun execute(request: REQ): RESP {
            target.addAll(extractTokens(request).map { it.toToken<BRAND>() })
            return delegateCall.execute(request)
        }
    }
}
