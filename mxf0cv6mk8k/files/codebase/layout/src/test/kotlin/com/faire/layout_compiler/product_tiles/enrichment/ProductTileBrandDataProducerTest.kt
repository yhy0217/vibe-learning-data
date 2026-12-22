package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.enrichment.brands.EnrichmentBrand
import com.faire.enrichment.products.producers.FaireFundedPromoAndEuropeanLocalDiscount
import com.faire.layout.product_tiles.presentation.BrandLocation
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireFundedPromo.PromoType
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Coffee Brand"
private const val BRAND_WITHOUT_PROMOS_NAME = "Brand without promos"
private const val AVG_RATING = "4.5"
private const val MINIMUM_ORDER_AMOUNT_CENTS = 100_00L
private const val UNFORMATTED_BASED_IN_CITY = "los angeles"
private const val LOCAL_DISCOUNT_BPS = 10_00L
private val BASED_IN_STATE = LegacyStateOrProvince.CA
private val BASED_IN_COUNTRY = Country.USA

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileBrandDataProducerTest {
    private val producer = ProductTileBrandDataProducer()

    private val brandToken = Token.generate<BRAND>()
    private val brandWithoutPromosToken = Token.generate<BRAND>()
    private val emptyLocation = BrandLocation(city = null, state = null, country = null)
    private val minimumOrderAmount = moneyOf(MINIMUM_ORDER_AMOUNT_CENTS, USD)

    @Test
    @Requirement("TILEENRICH-7")
    fun `builds the brand from its name, displayable minimum, rating and raw based-in location`() {
        val brands = produce(
            brand = enrichmentBrand(
                basedInCity = UNFORMATTED_BASED_IN_CITY,
                basedInState = BASED_IN_STATE,
                basedInCountry = BASED_IN_COUNTRY,
            ),
            minimumOrderAmount = minimumOrderAmount,
            avgRating = AVG_RATING,
        )

        assertThat(brands).isEqualTo(
            mapOf(
                brandToken to ProductTileBrandData(
                    token = brandToken,
                    name = BRAND_NAME,
                    location = BrandLocation(
                        city = UNFORMATTED_BASED_IN_CITY,
                        state = BASED_IN_STATE,
                        country = BASED_IN_COUNTRY,
                    ),
                    minimumOrderAmount = minimumOrderAmount,
                    avgBrandReviewRating = AVG_RATING,
                ),
            ),
        )
    }

    @Test
    fun `leaves the minimum empty when the displayable minimum is hidden for a visible Faire Source label`() {
        val brand = produce(minimumOrderAmount = null).getValue(brandToken)

        assertThat(brand.minimumOrderAmount).isNull()
    }

    @Test
    fun `leaves the rating empty when the brand has no displayable rating`() {
        val brand = produce(avgRating = null).getValue(brandToken)

        assertThat(brand.avgBrandReviewRating).isNull()
    }

    @Test
    @Requirement("TILEENRICH-7")
    fun `carries an empty location when the brand has no based-in fields`() {
        val brand = produce().getValue(brandToken)

        assertThat(brand.location).isEqualTo(emptyLocation)
    }

    @Test
    fun `sets the promo text inputs of each brand`() {
        val insiderBenefits = ApplicableMembershipBenefits(discountPercentage = 0)
        val catalogPromotion = BrandPromoCollection(type = BrandPromoCollection.Type.TIERED)
        val faireFundedPromo = FaireFundedPromo(promoType = PromoType.NEW_ARRIVALS_FREE_SHIPPING, freeShipping = true)
        val europeanLocalDiscount = FaireFundedPromo(promoType = PromoType.OPENING_ORDER_DISCOUNT, percentBps = LOCAL_DISCOUNT_BPS)

        val brands = producer.produces(
            brandsByToken = mapOf(
                brandToken to enrichmentBrand(token = brandToken, name = BRAND_NAME),
                brandWithoutPromosToken to enrichmentBrand(token = brandWithoutPromosToken, name = BRAND_WITHOUT_PROMOS_NAME),
            ),
            minimumOrderAmountByBrandToken = mapOf(brandToken to null, brandWithoutPromosToken to null),
            brandReviewsByBrandToken = mapOf(),
            insiderBenefitsByToken = mapOf(brandToken to insiderBenefits),
            catalogPromotionsByBrandToken = mapOf(brandToken to listOf(catalogPromotion)),
            faireFundedPromosAndEuropeanLocalDiscounts = mapOf(
                brandToken to FaireFundedPromoAndEuropeanLocalDiscount(
                    faireFundedPromo = faireFundedPromo,
                    europeanLocalDiscount = europeanLocalDiscount,
                ),
            ),
            freeShippingReasonsByBrandToken = mapOf(brandToken to FreeShippingReason.SELECT_FREE_SHIPPING),
        )

        assertThat(brands).isEqualTo(
            mapOf(
                brandToken to ProductTileBrandData(
                    token = brandToken,
                    name = BRAND_NAME,
                    location = emptyLocation,
                    insiderBenefits = insiderBenefits,
                    catalogPromotions = listOf(catalogPromotion),
                    faireFundedPromo = faireFundedPromo,
                    europeanLocalDiscount = europeanLocalDiscount,
                    freeShippingReason = FreeShippingReason.SELECT_FREE_SHIPPING,
                ),
                brandWithoutPromosToken to ProductTileBrandData(
                    token = brandWithoutPromosToken,
                    name = BRAND_WITHOUT_PROMOS_NAME,
                    location = emptyLocation,
                ),
            ),
        )
    }

    @Test
    fun `sets the fulfilment status of each brand`() {
        val brands = produce(brand = enrichmentBrand(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US))

        assertThat(brands.getValue(brandToken).fulfilledByFaireStatus).isEqualTo(ENROLLED_WITH_BENEFITS_US)
    }

    private fun produce(
        brand: EnrichmentBrand = enrichmentBrand(),
        minimumOrderAmount: FaireMoney? = this.minimumOrderAmount,
        avgRating: String? = null,
    ): Map<Token<BRAND>, ProductTileBrandData> {
        return producer.produces(
            brandsByToken = mapOf(brandToken to brand),
            minimumOrderAmountByBrandToken = mapOf(brandToken to minimumOrderAmount),
            brandReviewsByBrandToken = avgRating
                ?.let { mapOf(brandToken to BrandReviewData(avgRating = it, reviewCount = null)) }
                ?: mapOf(),
            insiderBenefitsByToken = mapOf(),
            catalogPromotionsByBrandToken = mapOf(),
            faireFundedPromosAndEuropeanLocalDiscounts = mapOf(),
            freeShippingReasonsByBrandToken = mapOf(),
        )
    }

    private fun enrichmentBrand(
        token: Token<BRAND> = brandToken,
        name: String = BRAND_NAME,
        basedInCity: String? = null,
        basedInState: LegacyStateOrProvince? = null,
        basedInCountry: Country? = null,
        fulfilledByFaireStatus: FulfilledByFaireStatusType? = null,
    ): EnrichmentBrand {
        return EnrichmentBrand(
            token = token,
            name = name,
            shipsFromCountry = null,
            basedInCountry = basedInCountry,
            madeInCountry = null,
            firstOrderMinimumAmountCents = null,
            reorderMinimumAmountCents = null,
            minimums = listOf(),
            shopCurrency = null,
            forbidsOnlineOnlyRetailers = false,
            forbidsBusinessUseBuyers = null,
            activeProductsCount = null,
            profileImage = null,
            squaredImage = null,
            fulfilledByFaireStatus = fulfilledByFaireStatus,
            basedInCity = basedInCity,
            basedInState = basedInState,
        )
    }
}
