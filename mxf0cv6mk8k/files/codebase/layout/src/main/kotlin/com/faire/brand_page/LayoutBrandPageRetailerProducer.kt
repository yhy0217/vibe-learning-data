package com.faire.brand_page

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.layout.persistence.OrderMinimumOverrideQueries
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.LayoutRetailerToRetailerProducer
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerOrderMinimumOverride
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The brand page's `Retailer?`: [LayoutRetailerToRetailerProducer]'s conversion plus the retailer's
 * `orderMinimumOverrides`, read from the `order_minimum_overrides` replica. The conversion alone leaves the overrides
 * empty, and three shared readers price an overridden brand's minimum as zero only when the override is there:
 * `EffectiveBrandMinimumProducer`, `BrandViewBannerInsiderPromoProducer` and the insider evergreen free-shipping minimum
 * in `BrandPromoStringCalculator`. A brand page graph lists this producer in place of [LayoutRetailerToRetailerProducer],
 * since both produce `Retailer?`.
 *
 *  - `retailer` is null for a session without a retailer. A retailer with no replica row is `notFound`, from the
 *    upstream `RetailerProducer`.
 *  - An override counts while its `createdAt` is within `ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS` of now, inclusive. Expired
 *    rows are deleted from the source table by a task that runs every 8 hours, and the delete does not reach the
 *    replica, so the window is applied on read. An expired override therefore stops counting as soon as it expires,
 *    not when the task next runs.
 *  - Every override of the retailer is included, not only the viewed brand's, because each reader looks up the brand it
 *    is pricing.
 *  - `brandName` is left unset; the readers only use `brandToken`.
 */
@Singleton
internal class LayoutBrandPageRetailerProducer @Inject constructor(
    private val layoutRetailerToRetailerProducer: LayoutRetailerToRetailerProducer,
    private val clock: Clock,
    private val settings: Settings,
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(layoutRetailer: LayoutRetailer?): Retailer? {
        val retailer = layoutRetailerToRetailerProducer.produces(layoutRetailer) ?: return null
        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return retailer

        val createdAfter = clock.currentDateTime().minusDays(settings.get(ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS))

        val overriddenBrandTokens = transactor.callReplicaReadOnly { session ->
            OrderMinimumOverrideQueries.getOverriddenBrandTokens(
                session = session,
                retailerToken = retailerToken,
                createdAfter = createdAfter,
            )
        }

        return retailer.copy(
            orderMinimumOverrides = overriddenBrandTokens.map { RetailerOrderMinimumOverride(brandToken = it.id) },
        )
    }
}
