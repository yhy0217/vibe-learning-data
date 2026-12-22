package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CREATED_AT = 1_000L
private const val UPDATED_AT = 2_000L
private const val PROCESSING_AT = 3_000L

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class FaireBrandOrderValidatorTest {
    private val validator = FaireBrandOrderValidator(Gson())

    @Test
    fun `is valid when timestamps are present and the order has a processingAt timestamp`() {
        val order = buildOrder(state = BrandOrder.State.PROCESSING, processingAt = PROCESSING_AT)

        assertThat(validator.isValid(order)).isTrue()
    }

    @Test
    fun `is valid without a processingAt timestamp when the order is still in a pre-processing state`() {
        val preProcessingStates = setOf(
            BrandOrder.State.NEW,
            BrandOrder.State.BRAND_CONTACTED,
            BrandOrder.State.CANCELED,
            BrandOrder.State.BACKORDERED,
            BrandOrder.State.PENDING_RETAILER_CONFIRMATION,
        )

        for (state in preProcessingStates) {
            val order = buildOrder(state = state, processingAt = null)

            assertThat(validator.isValid(order)).isTrue()
        }
    }

    @Test
    fun `is invalid when createdAt is missing`() {
        val order = buildOrder(state = BrandOrder.State.NEW, processingAt = null).copy(createdAt = null)

        assertThat(validator.isValid(order)).isFalse()
    }

    @Test
    fun `is invalid when updatedAt is missing`() {
        val order = buildOrder(state = BrandOrder.State.NEW, processingAt = null).copy(updatedAt = null)

        assertThat(validator.isValid(order)).isFalse()
    }

    @Test
    fun `is invalid without a processingAt timestamp once the order has left pre-processing states`() {
        val postBrandAcceptanceStates = setOf(
            BrandOrder.State.PROCESSING,
            BrandOrder.State.SHIPPED,
            BrandOrder.State.DELIVERED,
        )

        for (state in postBrandAcceptanceStates) {
            val order = buildOrder(state = state, processingAt = null)

            assertThat(validator.isValid(order)).isFalse()
        }
    }

    private fun buildOrder(state: BrandOrder.State, processingAt: Long?): InternalBrandOrder {
        return InternalBrandOrder(
            createdAt = CREATED_AT,
            updatedAt = UPDATED_AT,
            state = state,
            processingAt = processingAt,
        )
    }
}
