package com.faire.layout.proximity_insight

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.proximity_insight.BrandOrderedH3CellWriteQualifier.qualifies
import com.faire.proto.data.BrandOrder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandOrderedH3CellWriteQualifierTest {
    @ParameterizedTest
    @EnumSource(
        value = BrandOrder.State::class,
        names = [
            "BACKORDERED",
            "DELIVERED",
            "PROCESSING",
            "SHIPPED",
            "SHIPPED_WAITING_ON_CARRIER_DATA",
        ],
    )
    fun `orders the brand has accepted qualify`(state: BrandOrder.State) {
        assertThat(
            qualifies(
                state = state,
                isElevateOrder = false,
                isSampleOrder = false,
            ),
        ).isTrue()
    }

    @ParameterizedTest
    @EnumSource(
        value = BrandOrder.State::class,
        names = [
            "BACKORDERED",
            "DELIVERED",
            "PROCESSING",
            "SHIPPED",
            "SHIPPED_WAITING_ON_CARRIER_DATA",
        ],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `every other state does not qualify`(state: BrandOrder.State) {
        assertThat(
            qualifies(
                state = state,
                isElevateOrder = false,
                isSampleOrder = false,
            ),
        ).isFalse()
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `elevate orders do not qualify`(isSampleOrder: Boolean) {
        assertThat(
            qualifies(
                state = BrandOrder.State.PROCESSING,
                isElevateOrder = true,
                isSampleOrder = isSampleOrder,
            ),
        ).isFalse()
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `sample orders do not qualify`(isElevateOrder: Boolean) {
        assertThat(
            qualifies(
                state = BrandOrder.State.PROCESSING,
                isElevateOrder = isElevateOrder,
                isSampleOrder = true,
            ),
        ).isFalse()
    }
}
