package com.faire.carts.producers

import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.PromoStatus
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.persistence.BrandCartDetailsQueries
import com.faire.carts.producers.qualifiers.IsOnSaleCartPrioritizationEnabled
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Days

internal data class ActiveCartPromoEntry(
    val brandToken: Token<BRAND>,
    val promoStatus: CartPromoStatus,
    val earliestPromoEndAtMillis: Long? = null,
)

/**
 * Queries persisted `brand_cart_details` for active, unfiltered brand carts in the retailer's cart
 * and maps them to per-brand [CartPromoStatus] entries ordered by cart recency. Used by the promo
 * alert banner.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class ActiveCartPromoStatusesProducer @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        @IsOnSaleCartPrioritizationEnabled isOnSaleCartPrioritizationEnabled: Boolean,
    ): List<ActiveCartPromoEntry> {
        if (!isOnSaleCartPrioritizationEnabled) return listOf()

        val params = validatedGetCartRequest.retrievalParams
        if (params is PaginatedFilteredBrandCartRetrievalParams && params.cursor != null) return listOf()

        val now = clock.currentDateTime()
        val endingSoonCutoff = now.plusDays(CartPromoStatusProducer.ENDING_SOON_MAX_DAYS)
        val newCutoff = now.minusDays(CartPromoStatusProducer.NEW_MAX_DAYS)

        val summaries = transactor.callPrimaryReadOnly { session ->
            BrandCartDetailsQueries.findActiveTieredPromoSummaries(
                session = session,
                cartToken = validatedGetCartRequest.cartToken,
                now = now,
            )
        }

        val seenBrands = mutableSetOf<Token<BRAND>>()
        return summaries.mapNotNull { summary ->
            if (!seenBrands.add(summary.brandToken)) return@mapNotNull null

            val earliestEndAt = summary.earliestPromoEndAt
            val latestStartAt = summary.latestPromoStartAt
            when {
                earliestEndAt != null && earliestEndAt.isAfter(now) && !earliestEndAt.isAfter(endingSoonCutoff) -> {
                    ActiveCartPromoEntry(
                        brandToken = summary.brandToken,
                        promoStatus = CartPromoStatus(
                            status = PromoStatus.ENDING_SOON,
                            daysLeft = Days.daysBetween(now, earliestEndAt).days,
                        ),
                        earliestPromoEndAtMillis = earliestEndAt.millis,
                    )
                }
                latestStartAt != null && !latestStartAt.isBefore(newCutoff) && !latestStartAt.isAfter(now) -> {
                    ActiveCartPromoEntry(
                        brandToken = summary.brandToken,
                        promoStatus = CartPromoStatus(
                            status = PromoStatus.NEW,
                            saleStartedAtMillis = latestStartAt.millis,
                        ),
                    )
                }
                else -> null
            }
        }
    }
}
