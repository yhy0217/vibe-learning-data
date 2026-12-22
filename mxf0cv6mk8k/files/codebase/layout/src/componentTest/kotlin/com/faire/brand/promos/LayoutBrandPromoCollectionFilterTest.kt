package com.faire.brand.promos

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.misk.logging.MinimalTestLoggingModule
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoDiscountAmount
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Membership
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
@MiskTest(startService = false)
internal class LayoutBrandPromoCollectionFilterTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(MinimalTestLoggingModule)
        }
    }

    private val retailerOrderedBrandsCache = mockk<RetailerOrderedBrandsCache>()
    private val layoutRetailerProvider = mockk<ActionScopedOptional<LayoutRetailer>>()
    private val brandPromoCollectionFilter = mockk<BrandPromoCollectionFilter>()
    private val dataLoader = mockk<BrandPromoCollectionFilteringService.DataLoader>()

    private val filter by lazy {
        LayoutBrandPromoCollectionFilter(
            retailerOrderedBrandsCache = retailerOrderedBrandsCache,
            layoutRetailerProvider = layoutRetailerProvider,
            brandPromoCollectionFilter = brandPromoCollectionFilter,
            dataLoader = dataLoader,
        )
    }

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `filterInSession returns promoCollections unchanged when no retailer is in scope`() {
        every { layoutRetailerProvider.getIfInScope() } returns null
        val promoCollections = listOf(promoCollection(code = "unrestricted"))

        val result = filter.filterInSession(promoCollections)

        assertThat(result).isEqualTo(promoCollections)
    }

    @Test
    fun `filterInSession derives retailer criteria from the in-scope LayoutRetailer and delegates to the generic filter`() {
        val lastOrderAt = DateTime(2024, 1, 1, 0, 0)
        every { layoutRetailerProvider.getIfInScope() } returns LayoutRetailer(
            token = retailerToken.id,
            countryCode = Country.FRA.iso3166alpha3.name,
            lastOrderedAtMillis = lastOrderAt.millis,
            isLatestMembershipActive = true,
            latestMembershipState = Membership.State.ACTIVE,
            currencyCode = CurrencyUnit.EUR.code,
        )
        every {
            retailerOrderedBrandsCache.getBrandsOrderedByRetailer(retailerToken, lastOrderAt.millis)
        } returns setOf(brandToken)
        every { dataLoader.getEligibleTargetedCollectionTokens(retailerToken) } returns setOf()
        val eligibleCollection = promoCollection(code = "eligible")
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                bestGeoConstraint = GeoConstraint(country = Country.FRA.iso3166alpha3),
                brandsWithUncancelledOrders = setOf(brandToken),
                promotionalEventFilterCriteria = PromotionalEventFilterCriteria(includeInsiderDayPromosIfApplicable = true),
                promoCollections = any(),
                filterIneligibleBrandPromosFromResult = true,
                eligibleTargetedCollectionTokens = setOf(),
            )
        } returns mapOf(brandToken to listOf(eligibleCollection))

        val result = filter.filterInSession(listOf(promoCollection(code = "unrestricted")))

        assertThat(result.map { it.code }).containsExactly("eligible")
    }

    @Test
    fun `filter flattens the eligible promo collections grouped per brand by the generic filter`() {
        stubNoOrderHistoryOrTargetedEligibility()
        val otherBrandToken = Token.generate<BRAND>()
        val brandCollection = promoCollection(code = "brand", brandToken = brandToken)
        val otherBrandCollection = promoCollection(code = "otherBrand", brandToken = otherBrandToken)
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = any(),
                bestGeoConstraint = any(),
                brandsWithUncancelledOrders = any(),
                promotionalEventFilterCriteria = any(),
                promoCollections = any(),
                filterIneligibleBrandPromosFromResult = any(),
                eligibleTargetedCollectionTokens = any(),
            )
        } returns mapOf(
            brandToken to listOf(brandCollection),
            otherBrandToken to listOf(otherBrandCollection),
        )

        val result = filter.filter(promoRetailer(), listOf(brandCollection, otherBrandCollection))

        assertThat(result.map { it.code }).containsExactlyInAnyOrder("brand", "otherBrand")
    }

    @Test
    fun `filter overrides the promo discount amount using the retailer currency`() {
        stubNoOrderHistoryOrTargetedEligibility()
        val promoWithEurOption = promoCollection(
            code = "unrestricted",
            discountAmounts = listOf(moneyOf(50_00L, CurrencyUnit.USD), moneyOf(45_00L, CurrencyUnit.EUR)),
        )
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = any(),
                bestGeoConstraint = any(),
                brandsWithUncancelledOrders = any(),
                promotionalEventFilterCriteria = any(),
                promoCollections = any(),
                filterIneligibleBrandPromosFromResult = any(),
                eligibleTargetedCollectionTokens = any(),
            )
        } returns mapOf(brandToken to listOf(promoWithEurOption))

        val result = filter.filter(promoRetailer(currency = CurrencyUnit.EUR), listOf(promoWithEurOption))

        val overriddenPromo = result.single().promos.single()
        assertThat(overriddenPromo.discountAmount?.currency).isEqualTo(CurrencyUnit.EUR.code)
        assertThat(overriddenPromo.discountCents).isEqualTo(45_00L)
    }

    private fun stubNoOrderHistoryOrTargetedEligibility() {
        every { retailerOrderedBrandsCache.getBrandsOrderedByRetailer(any(), any()) } returns setOf()
        every { dataLoader.getEligibleTargetedCollectionTokens(any()) } returns setOf()
    }

    private fun promoRetailer(
        country: Country = Country.USA,
        currency: CurrencyUnit = CurrencyUnit.USD,
        hasActiveMembership: Boolean = false,
    ): LayoutBrandPromoCollectionFilter.PromoRetailer = LayoutBrandPromoCollectionFilter.PromoRetailer(
        retailerToken = retailerToken,
        country = country,
        lastOrderAt = null,
        hasActiveMembership = hasActiveMembership,
        currency = currency,
    )

    private fun promoCollection(
        code: String,
        brandToken: Token<BRAND> = this.brandToken,
        discountAmounts: List<FaireMoney> = listOf(),
    ): BrandPromoCollection = BrandPromoCollection(
        token = "bpc_$code",
        brandToken = brandToken.id,
        code = code,
        promos = listOf(
            BrandPromo(
                token = "bp_$code",
                discountAmounts = discountAmounts.map { BrandPromoDiscountAmount(discountAmount = it) },
            ),
        ),
    )
}
