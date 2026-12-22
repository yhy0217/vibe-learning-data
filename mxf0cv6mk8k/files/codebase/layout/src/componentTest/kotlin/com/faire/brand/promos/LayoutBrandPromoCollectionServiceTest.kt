package com.faire.brand.promos

import com.faire.address.Country
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbRetailer
import com.faire.misk.logging.MinimalTestLoggingModule
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.persistence.Transactor
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val EVENT_TYPE = PromotionalEventType.FAIRE_MARKET_JANUARY_2026

@TagProductArea(ProductArea.BRAND_PROMOS)
@MiskTest(startService = false)
internal class LayoutBrandPromoCollectionServiceTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(MinimalTestLoggingModule)
        }
    }

    private val brandPromoCollectionFilter = mockk<BrandPromoCollectionFilter>()
    private val brandRestrictionRulesDataLoader = mockk<BrandRestrictionRules.DataLoader>()
    private val brandRestrictions = mockk<BrandRestrictions>()
    private val filteringServiceDataLoader = mockk<BrandPromoCollectionFilteringService.DataLoader>()
    private val layoutBrandPromoCollectionFilter = mockk<LayoutBrandPromoCollectionFilter>()
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()
    private val promotionalEventCatalogBrandPromoCollectionCache = mockk<PromotionalEventCatalogBrandPromoCollectionCache>()
    private val retailerOrderedBrandsCache = mockk<RetailerOrderedBrandsCache>()
    private val wireCache = mockk<WireCache>()

    private val service by lazy {
        LayoutBrandPromoCollectionService(
            brandPromoCollectionFilter = brandPromoCollectionFilter,
            brandRestrictionRulesDataLoader = brandRestrictionRulesDataLoader,
            brandRestrictions = brandRestrictions,
            clock = mockk<Clock>(),
            filteringServiceDataLoader = filteringServiceDataLoader,
            layoutBrandPromoCollectionFilter = layoutBrandPromoCollectionFilter,
            nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
            promotionalEventCatalogBrandPromoCollectionCache = promotionalEventCatalogBrandPromoCollectionCache,
            retailerOrderedBrandsCache = retailerOrderedBrandsCache,
            wireCache = wireCache,
            transactor = mockk<Transactor>(),
            wireAdapter = mockk<WireAdapter>(),
            caffeineProvider = mockk<CaffeineProvider>(relaxed = true),
        )
    }

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `returns no eligible promo collections when there is no next or active promotional event`() {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(identifier = any()) } returns
            NullablePromotionalEvent(promotionalEvent = null)

        val result = service.getEligiblePromoCollectionsForNextOrActivePromotionalEventFromCache(retailerToken)

        assertThat(result).doesNotContainKey(brandToken)
    }

    @Test
    fun `returns the promo collection for a brand the retailer is eligible to see`() {
        val promoCollection = stubActiveMarketEventWithPromoCollection()
        val brandRestrictionsRetailer = stubBrandRestrictionsRetailer()
        val brandRestrictionsBrand = stubBrandRestrictionsBrand()
        every { brandRestrictions.isBrandForbidden(brandRestrictionsBrand, brandRestrictionsRetailer) } returns false
        every { brandRestrictions.bestRestrictionGeoConstraint(brandRestrictionsRetailer) } returns null
        every { retailerOrderedBrandsCache.getBrandsOrderedByRetailer(any(), any()) } returns setOf()
        every {
            wireCache.getEntitiesBatchedString(
                DbRetailer.WIRE_CACHE_NAME,
                DbRetailer::class.java,
                LayoutRetailer.ADAPTER,
                listOf(retailerToken.id),
            )
        } returns mapOf(retailerToken.id to LayoutRetailer(token = retailerToken.id))
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                bestGeoConstraint = any(),
                brandsWithUncancelledOrders = any(),
                promotionalEventFilterCriteria = any(),
                promoCollections = any(),
                filterIneligibleBrandPromosFromResult = any(),
                eligibleTargetedCollectionTokens = any(),
            )
        } returns mapOf(brandToken to listOf(promoCollection))
        every { filteringServiceDataLoader.getEligibleTargetedCollectionTokens(retailerToken) } returns setOf()

        val result = service.getEligiblePromoCollectionsForNextOrActivePromotionalEventFromCache(retailerToken)

        assertThat(result.getValue(brandToken).token).isEqualTo(promoCollection.token)
    }

    @Test
    fun `excludes a brand the retailer is forbidden from seeing`() {
        stubActiveMarketEventWithPromoCollection()
        val brandRestrictionsRetailer = stubBrandRestrictionsRetailer()
        val brandRestrictionsBrand = stubBrandRestrictionsBrand()
        every { brandRestrictions.isBrandForbidden(brandRestrictionsBrand, brandRestrictionsRetailer) } returns true

        val result = service.getEligiblePromoCollectionsForNextOrActivePromotionalEventFromCache(retailerToken)

        assertThat(result).doesNotContainKey(brandToken)
    }

    private fun stubActiveMarketEventWithPromoCollection(): BrandPromoCollection {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(identifier = any()) } returns
            NullablePromotionalEvent(
                NullablePromotionalEvent.PromotionalEvent(
                    isInsiderEarlyAccess = false,
                    hasEnded = false,
                    response = CurrentPromotionalEventResponse(),
                    type = EVENT_TYPE,
                    eventName = null,
                    insiderEarlyAccessStartAt = null,
                    startAt = DateTime(2024, 1, 1, 0, 0),
                    endAt = DateTime(2024, 1, 5, 0, 0),
                    isShowtimeForRetailer = true,
                    brandPortalLaunchTime = null,
                ),
            )
        val promoCollection = BrandPromoCollection(token = "bpc_market", brandToken = brandToken.id)
        every { promotionalEventCatalogBrandPromoCollectionCache.getAll(EVENT_TYPE) } returns
            mapOf(brandToken to promoCollection)
        return promoCollection
    }

    private fun stubBrandRestrictionsRetailer(): BrandRestrictionsRetailer {
        val brandRestrictionsRetailer = BrandRestrictionsRetailer(
            token = retailerToken,
            bestAddressState = null,
            bestAddressCountry = Country.USA,
            country = Country.USA,
            onlineOnly = false,
            socialSeller = false,
            isReseller = false,
            lastOrderAt = null,
        )
        every { brandRestrictionRulesDataLoader.getRetailer(retailerToken) } returns brandRestrictionsRetailer
        return brandRestrictionsRetailer
    }

    private fun stubBrandRestrictionsBrand(): BrandRestrictionsBrand {
        val brandRestrictionsBrand = BrandRestrictionsBrand(
            token = brandToken,
            forbidsSocialMediaOnlyRetailers = false,
            forbidsOnlineOnlyRetailers = false,
            forbidsBusinessUseBuyers = false,
            restrictedGeoConstraints = listOf(),
            forbiddenStates = listOf(),
        )
        every { brandRestrictionRulesDataLoader.getBrands(setOf(brandToken)) } returns
            mapOf(brandToken to brandRestrictionsBrand)
        return brandRestrictionsBrand
    }
}
