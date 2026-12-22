package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.OptionSnapshot
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption

internal object ProductOptionsWireCacheTestFixtures {
    const val DEFAULT_VERSION = 3L
    private const val EXPECTED_SHIP_DATE_MILLIS = 1_765_000_000_000L
    private const val EXPECTED_SHIP_WINDOW_DAYS = 7L
    private const val BACKORDERED_UNTIL_MILLIS = 1_766_000_000_000L
    private const val STOP_SELLING_AT_MILLIS = 1_767_000_000_000L

    fun layoutProductOption(
        token: String?,
        state: Product.State = Product.State.FOR_SALE,
    ): LayoutProductOption {
        return LayoutProductOption(
            token = token,
            version = DEFAULT_VERSION,
            state = state,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            brandAvailability = Product.BrandAvailability.IN_STOCK,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            soldInPrePacks = false,
            expectedShipDate = EXPECTED_SHIP_DATE_MILLIS,
            expectedShipWindowDays = EXPECTED_SHIP_WINDOW_DAYS,
            backorderedUntilDate = BACKORDERED_UNTIL_MILLIS,
            stopSellingAt = STOP_SELLING_AT_MILLIS,
        )
    }

    fun optionSnapshot(
        token: Token<PRODUCT_OPTION>,
        state: Product.State = Product.State.FOR_SALE,
    ): OptionSnapshot {
        return OptionSnapshot(
            token = token.id,
            version = DEFAULT_VERSION,
            state = state,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            brandAvailability = Product.BrandAvailability.IN_STOCK,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            soldInPrePacks = false,
            expectedShipDateMillis = EXPECTED_SHIP_DATE_MILLIS,
            expectedShipWindowDays = EXPECTED_SHIP_WINDOW_DAYS,
            backorderedUntilDateMillis = BACKORDERED_UNTIL_MILLIS,
            stopSellingAtMillis = STOP_SELLING_AT_MILLIS,
        )
    }
}
