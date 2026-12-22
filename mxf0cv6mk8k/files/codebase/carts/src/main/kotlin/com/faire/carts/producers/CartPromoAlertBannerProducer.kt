package com.faire.carts.producers

import com.faire.brand.promos.PromoStatus
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.producers.qualifiers.IsOnSaleCartPrioritizationEnabled
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartPromoAlertBanner
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_BRAND_NAMES_LISTED = 2

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartPromoAlertBannerProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val cartBrandLoader: CartBrandLoader,
) : Producer {
    @Produces
    fun produces(
        activeCartPromoStatuses: List<ActiveCartPromoEntry>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        promoDescriptionsByBrandToken: Map<Token<BRAND>, String>,
        validatedGetCartRequest: ValidatedGetCartRequest,
        @IsOnSaleCartPrioritizationEnabled isOnSaleCartPrioritizationEnabled: Boolean,
    ): CartPromoAlertBanner? {
        if (!isOnSaleCartPrioritizationEnabled) return null

        val params = validatedGetCartRequest.retrievalParams
        val isPaginatedFollowUpPage = params is PaginatedFilteredBrandCartRetrievalParams && params.cursor != null
        if (isPaginatedFollowUpPage) return null

        val endingSoon = activeCartPromoStatuses
            .filter { it.promoStatus.status == PromoStatus.ENDING_SOON }
            .sortedWith(
                compareBy<ActiveCartPromoEntry> { it.earliestPromoEndAtMillis ?: Long.MAX_VALUE }
                    .thenBy { it.promoStatus.daysLeft ?: Int.MAX_VALUE },
            )
        val new = activeCartPromoStatuses
            .filter { it.promoStatus.status == PromoStatus.NEW }
            .sortedByDescending { it.promoStatus.saleStartedAtMillis ?: Long.MIN_VALUE }
        val targetedCount = endingSoon.size + new.size
        if (targetedCount == 0) return null

        val displayedBrandTokens = when {
            endingSoon.isNotEmpty() && new.isNotEmpty() -> setOf(endingSoon.first().brandToken, new.first().brandToken)
            endingSoon.isNotEmpty() -> endingSoon.take(MAX_BRAND_NAMES_LISTED).mapToSet { it.brandToken }
            else -> new.take(MAX_BRAND_NAMES_LISTED).mapToSet { it.brandToken }
        }
        val brandNamesByToken = resolveBrandNames(displayedBrandTokens, cartBrands)
        val ctaText = stringTranslator.get(
            "cart.promo_alert_banner.cta",
            mapOf("count" to targetedCount.toLong()),
        )

        return when {
            endingSoon.isNotEmpty() && new.isNotEmpty() -> buildMixedBanner(
                endingSoon = endingSoon,
                new = new,
                brandNamesByToken = brandNamesByToken,
                ctaText = ctaText,
            )
            endingSoon.isNotEmpty() -> buildEndingSoonBanner(
                endingSoon = endingSoon,
                brandNamesByToken = brandNamesByToken,
                promoDescriptionsByBrandToken = promoDescriptionsByBrandToken,
                ctaText = ctaText,
            )
            else -> buildNewBanner(
                new = new,
                brandNamesByToken = brandNamesByToken,
                promoDescriptionsByBrandToken = promoDescriptionsByBrandToken,
                ctaText = ctaText,
            )
        }
    }

    private fun buildMixedBanner(
        endingSoon: List<ActiveCartPromoEntry>,
        new: List<ActiveCartPromoEntry>,
        brandNamesByToken: Map<Token<BRAND>, String>,
        ctaText: String,
    ): CartPromoAlertBanner {
        val endingSoonSentence = stringTranslator.get(
            "cart.promo_alert_banner.title.mixed.ending_soon",
            mapOf("count" to endingSoon.size.toLong()),
        )
        val newSentence = stringTranslator.get(
            "cart.promo_alert_banner.title.mixed.new",
            mapOf("count" to new.size.toLong()),
        )
        val title = stringTranslator.get(
            "cart.promo_alert_banner.title.mixed",
            mapOf("endingSoon" to endingSoonSentence, "new" to newSentence),
        )
        val endingSoonBrands = brandNamesWithOthers(endingSoon, brandNamesByToken)
        val newBrands = brandNamesWithOthers(new, brandNamesByToken)
        val subtitle = if (endingSoonBrands != null && newBrands != null) {
            stringTranslator.get(
                "cart.promo_alert_banner.subtitle.mixed",
                mapOf(
                    "endingSoonBrands" to endingSoonBrands,
                    "newBrands" to newBrands,
                ),
            )
        } else {
            null
        }
        return CartPromoAlertBanner(
            title = title,
            titleShort = endingSoonSentence,
            titleLineTwoShort = newSentence,
            subtitle = subtitle,
            ctaText = ctaText,
            endingSoonCount = endingSoon.size.toLong(),
            newCount = new.size.toLong(),
        )
    }

    private fun buildEndingSoonBanner(
        endingSoon: List<ActiveCartPromoEntry>,
        brandNamesByToken: Map<Token<BRAND>, String>,
        promoDescriptionsByBrandToken: Map<Token<BRAND>, String>,
        ctaText: String,
    ): CartPromoAlertBanner {
        val title = stringTranslator.get(
            "cart.promo_alert_banner.title.ending_soon",
            mapOf("count" to endingSoon.size.toLong()),
        )
        val subtitle = if (endingSoon.size == 1) {
            val entry = endingSoon.single()
            val brandName = brandNamesByToken[entry.brandToken]
            val offer = promoDescriptionsByBrandToken[entry.brandToken]?.takeIf(String::isNotBlank)
            if (brandName != null && offer != null) {
                stringTranslator.get(
                    "cart.promo_alert_banner.subtitle.ending_soon.single",
                    mapOf(
                        "brandName" to brandName,
                        "offer" to offer,
                        "days" to (entry.promoStatus.daysLeft ?: 0).toLong(),
                    ),
                )
            } else {
                null
            }
        } else {
            brandNamesWithOtherBrands(endingSoon, brandNamesByToken)?.let { brands ->
                stringTranslator.get(
                    "cart.promo_alert_banner.subtitle.ending_soon.several",
                    mapOf("brands" to brands),
                )
            }
        }
        return CartPromoAlertBanner(
            title = title,
            titleShort = title,
            titleLineTwoShort = null,
            subtitle = subtitle,
            ctaText = ctaText,
            endingSoonCount = endingSoon.size.toLong(),
            newCount = 0L,
        )
    }

    private fun buildNewBanner(
        new: List<ActiveCartPromoEntry>,
        brandNamesByToken: Map<Token<BRAND>, String>,
        promoDescriptionsByBrandToken: Map<Token<BRAND>, String>,
        ctaText: String,
    ): CartPromoAlertBanner {
        val title = stringTranslator.get(
            "cart.promo_alert_banner.title.new",
            mapOf("count" to new.size.toLong()),
        )
        val subtitle = if (new.size == 1) {
            val entry = new.single()
            val brandName = brandNamesByToken[entry.brandToken]
            val offer = promoDescriptionsByBrandToken[entry.brandToken]?.takeIf(String::isNotBlank)
            if (brandName != null && offer != null) {
                stringTranslator.get(
                    "cart.promo_alert_banner.subtitle.new.single",
                    mapOf(
                        "brandName" to brandName,
                        "offer" to offer,
                    ),
                )
            } else {
                null
            }
        } else {
            brandNamesWithOtherBrands(new, brandNamesByToken)?.let { brands ->
                stringTranslator.get(
                    "cart.promo_alert_banner.subtitle.new.several",
                    mapOf("brands" to brands),
                )
            }
        }
        return CartPromoAlertBanner(
            title = title,
            titleShort = title,
            titleLineTwoShort = null,
            subtitle = subtitle,
            ctaText = ctaText,
            endingSoonCount = 0L,
            newCount = new.size.toLong(),
        )
    }

    private fun resolveBrandNames(
        brandTokens: Set<Token<BRAND>>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
    ): Map<Token<BRAND>, String> {
        val missingTokens = brandTokens - cartBrands.keys
        val loadedMissingBrands = if (missingTokens.isEmpty()) {
            mapOf()
        } else {
            cartBrandLoader.loadCartBrands(brandTokens = missingTokens, allowStale = true)
        }
        return buildMap {
            for (brandToken in brandTokens) {
                val name = (cartBrands[brandToken] ?: loadedMissingBrands[brandToken])
                    ?.name
                    ?.takeIf(String::isNotBlank)
                if (name != null) {
                    put(brandToken, name)
                }
            }
        }
    }

    private fun brandNamesWithOtherBrands(
        entries: List<ActiveCartPromoEntry>,
        brandNamesByToken: Map<Token<BRAND>, String>,
    ): String? {
        val listedNames = entries.take(MAX_BRAND_NAMES_LISTED).mapNotNull { brandNamesByToken[it.brandToken] }
        if (listedNames.isEmpty()) return null
        val remainingCount = entries.size - listedNames.size
        if (remainingCount <= 0) return stringTranslator.concatenateListWithAnd(listedNames)
        val otherBrands = stringTranslator.get(
            "cart.promo_alert_banner.brands.other_brands",
            mapOf("count" to remainingCount.toLong()),
        )
        return stringTranslator.concatenateListWithAnd(listedNames + otherBrands)
    }

    private fun brandNamesWithOthers(
        entries: List<ActiveCartPromoEntry>,
        brandNamesByToken: Map<Token<BRAND>, String>,
    ): String? {
        val firstName = brandNamesByToken[entries.first().brandToken] ?: return null
        if (entries.size == 1) return firstName
        val others = stringTranslator.get(
            "cart.promo_alert_banner.brands.others",
            mapOf("count" to (entries.size - 1).toLong()),
        )
        return stringTranslator.concatenateListWithAnd(listOf(firstName, others))
    }
}
