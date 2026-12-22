package com.faire.product_detail_page.producers

import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.NullablePromotionalEvent.PromotionalEvent
import com.faire.brand.promos.fromLayoutRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullValues
import com.faire.core.protos.strictSingleBrandFundedShopwidePromoOrNull
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Resolves the single promo collection shown on the product page, rewrites its descriptions, applies discount
 * matching to each promo (matching the monolith's `BrandPromoDiscountMatchingFilter` with default
 * `updateDescriptions = true`), and converts promo amounts to the viewer's currency.
 *
 * A promotional-event collection wins over a catalog one, and only a strictly single brand-funded shopwide promo
 * qualifies as the catalog candidate — a brand running several overlapping promos gets none rather than an
 * arbitrary pick.
 *
 * Takes [LayoutRetailer] where the monolith producer takes the `Retailer` proto, because the only thing the
 * retailer is used for is building a [BrandPromoDescriptionsRetailer], and the monolith's `fromRetailer` lives in
 * `backend-brand-promos-api`, which Layout cannot reach. [fromLayoutRetailer] reads the same token, country and
 * last-ordered-at that `toRetailerProto` would have copied onto the `Retailer` proto, so this drops a conversion
 * hop rather than changing the data.
 */
@Singleton
internal class BrandActivePromosProducer @Inject constructor(
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val brandPromoDescriptions: BrandPromoDescriptions,
    private val moneyChanger: MoneyChanger,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produces(
        brandToken: Token<BRAND>,
        retailer: LayoutRetailer?,
        catalogPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
        promotionalEvent: PromotionalEvent?,
        faireFundedPromos: FaireFundedPromosProducer.Result,
        promotionalEventPromoCollections: Map<Token<BRAND>, BrandPromoCollection>,
    ): List<BrandPromoCollection> {
        val catalogBrandPromos = catalogPromoCollections.mapNotNullValues { (_, promoCollections) ->
            promoCollections.strictSingleBrandFundedShopwidePromoOrNull()
        }
        val activePromoCollection = promotionalEventPromoCollections[brandToken]
            ?: catalogBrandPromos[brandToken]
            ?: return listOf()

        val promoDescriptionsRetailer = retailer?.let { BrandPromoDescriptionsRetailer.fromLayoutRetailer(it) }
        val matchedPromoCollections = catalogPromoCollections[brandToken]?.map { brandPromo ->
            brandPromoDiscountMatcher.match(brandPromo, promotionalEvent?.type)
        } ?: listOf()
        val faireFundedPromo = faireFundedPromos.faireFundedPromos[brandToken]
        val localDiscountPromo = faireFundedPromos.europeanLocalDiscountPromos[brandToken]

        val targetCurrency = userSessionCurrencyProvider.get()
        val brandPromos = activePromoCollection.promos.map { brandPromo ->
            val description = brandPromoDescriptions.getDescription(
                retailer = promoDescriptionsRetailer,
                brandPromos = listOf(brandPromo),
                faireFundedPromo = faireFundedPromo,
                hasInsiderFreeShipping = false,
            )

            val matchedBrandPromo = brandPromoDiscountMatcher.match(
                brandPromo.copy(shortDescription = description, longDescription = description),
            )
            convert(matchedBrandPromo, targetCurrency)
        }

        val collectionDescription = brandPromoDescriptions.getCollectionDescriptionWithLocalDiscount(
            retailer = promoDescriptionsRetailer,
            brandPromoCollections = matchedPromoCollections,
            faireFundedPromo = faireFundedPromo,
            localDiscountPromo = localDiscountPromo,
            hasInsiderFreeShipping = false,
        )

        return listOf(activePromoCollection.copy(description = collectionDescription, promos = brandPromos))
    }

    private fun convert(brandPromo: BrandPromo, targetCurrency: CurrencyUnit): BrandPromo {
        val minimumAmount = brandPromo.minimumAmount?.let { moneyChanger.convert(it, targetCurrency) }
        val discountAmount = brandPromo.discountAmount?.let { moneyChanger.convert(it, targetCurrency) }
        return brandPromo.copy(
            minimumAmount = minimumAmount,
            minimumCents = minimumAmount?.amountCents ?: brandPromo.minimumCents,
            discountAmount = discountAmount,
            discountCents = discountAmount?.amountCents ?: brandPromo.discountCents,
        )
    }
}
