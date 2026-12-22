package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateResolution

/**
 * The preorder fields set on a classified option in a create or update request.
 */
internal data class PreorderOptionFields(
    val orderabilityType: OrderabilityType,
    val expectedShipDate: Long?,
    val expectedShipWindowDays: Long?,
    val stopSellingAt: Long?,
) {
    companion object {
        fun fromPreorderDateResolution(resolution: PreorderDateResolution): PreorderOptionFields? {
            return when (resolution) {
                is PreorderDateResolution.Preorder -> PreorderOptionFields(
                    orderabilityType = OrderabilityType.PREORDER,
                    expectedShipDate = PreorderDateFormatConverter.toEpochMillis(resolution.shipWindow.interval.start),
                    expectedShipWindowDays = resolution.shipWindow.interval.days,
                    stopSellingAt = resolution.orderDeadline?.let { orderDeadline ->
                        PreorderDateFormatConverter.toEpochMillis(orderDeadline.date)
                    },
                )
                is PreorderDateResolution.NeedsBrandReview -> PreorderOptionFields(
                    orderabilityType = OrderabilityType.PREORDER,
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                    stopSellingAt = null,
                )
                is PreorderDateResolution.KeepFairePreorderDates -> null
            }
        }
    }
}
