package com.faire.product_detail_page.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.EXCLUSIVITY_AVAILABLE
import com.faire.proto.data.InformationMessage.Type.FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO
import com.faire.proto.data.InformationMessage.Type.SHIPS_FROM
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val SHIPS_FROM_MESSAGE = InformationMessage(type = SHIPS_FROM, text = "Ships from Italy")
private val FIRST_ORDER_MESSAGE = InformationMessage(type = INTERNATIONAL_SHIPPING_PROMO, text = "Free shipping")
private val RESTRICTION_MESSAGE = InformationMessage(type = SHIPS_FROM, text = "Cannot ship here")
private val FREE_RETURNS_MESSAGE = InformationMessage(type = FREE_RETURNS_ON_FIRST_ORDER, text = "Free returns")
private val EXCLUSIVITY_MESSAGE = InformationMessage(type = EXCLUSIVITY_AVAILABLE, text = "Exclusivity available")
private val SHIPPING_MESSAGE = InformationMessage(type = INTERNATIONAL_SHIPPING_PROMO, text = "Duties included")

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductInfoTextsProducerTest {
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val producer = ProductInfoTextsProducer(requestInformationProvider)

    @Test
    fun `messages are emitted in the monolith's rendered order`() {
        givenIsMobileApp(false)

        val result = produces(
            productFirstOrderBenefitPromoMessage = FIRST_ORDER_MESSAGE,
            productRestrictionMessages = RESTRICTION_MESSAGE,
            productFreeReturnsMessage = FREE_RETURNS_MESSAGE,
            productExclusivityMessage = EXCLUSIVITY_MESSAGE,
            productShippingMessages = Result.success(listOf(SHIPPING_MESSAGE)),
        )

        assertThat(result).containsExactly(
            SHIPS_FROM_MESSAGE,
            FIRST_ORDER_MESSAGE,
            RESTRICTION_MESSAGE,
            FREE_RETURNS_MESSAGE,
            EXCLUSIVITY_MESSAGE,
            SHIPPING_MESSAGE,
        )
    }

    @Test
    fun `the exclusivity message is dropped on mobile`() {
        givenIsMobileApp(true)

        val result = produces(productExclusivityMessage = EXCLUSIVITY_MESSAGE)

        assertThat(result).doesNotContain(EXCLUSIVITY_MESSAGE)
    }

    @Test
    fun `the free returns message survives on mobile, unlike the exclusivity message`() {
        givenIsMobileApp(true)

        val result = produces(
            productFreeReturnsMessage = FREE_RETURNS_MESSAGE,
            productExclusivityMessage = EXCLUSIVITY_MESSAGE,
        )

        assertThat(result).containsExactly(SHIPS_FROM_MESSAGE, FREE_RETURNS_MESSAGE)
    }

    @Test
    fun `absent messages are dropped rather than emitted as gaps`() {
        givenIsMobileApp(false)

        val result = produces()

        assertThat(result).containsExactly(SHIPS_FROM_MESSAGE)
    }

    @Test
    fun `a failed shipping message read contributes nothing instead of propagating`() {
        givenIsMobileApp(false)

        val result = produces(productShippingMessages = Result.failure(IllegalStateException("replica down")))

        assertThat(result).containsExactly(SHIPS_FROM_MESSAGE)
    }

    private fun givenIsMobileApp(isMobileApp: Boolean) {
        every { requestInformationProvider.getIfInScope()?.isMobileApp } returns isMobileApp
    }

    private fun produces(
        productFirstOrderBenefitPromoMessage: InformationMessage? = null,
        productFreeReturnsMessage: InformationMessage? = null,
        productRestrictionMessages: InformationMessage? = null,
        productExclusivityMessage: InformationMessage? = null,
        productShippingMessages: Result<List<InformationMessage>> = Result.success(listOf()),
    ): List<InformationMessage> = producer.produces(
        shipsFromInfo = ProductPageShipsFromInfo(
            message = SHIPS_FROM_MESSAGE,
            dutyStatus = ShipmentDuties.NO_DUTIES,
        ),
        productFirstOrderBenefitPromoMessage = productFirstOrderBenefitPromoMessage,
        productFreeReturnsMessage = productFreeReturnsMessage,
        productRestrictionMessages = productRestrictionMessages,
        productExclusivityMessage = productExclusivityMessage,
        productShippingMessages = productShippingMessages,
    )
}
