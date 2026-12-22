package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.OTHER_PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val LIVE_CONTAINER_TOKEN = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftValidatorUnitTest {
    @Test
    fun `the same product option in different containers is accepted`() {
        val draft = FulfillmentInboundShipmentDraftFactory.draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(),
                FulfillmentInboundShipmentDraftFactory.container(),
            ),
        )

        assertThatCode { FulfillmentInboundShipmentDraftValidator.validate(draft) }.doesNotThrowAnyException()
    }

    @Test
    fun `the same product option twice in a container is rejected with the container and the option`() {
        val draft = FulfillmentInboundShipmentDraftFactory.draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(),
                FulfillmentInboundShipmentDraftFactory.container(
                    items = listOf(
                        FulfillmentInboundShipmentDraftFactory.item(),
                        FulfillmentInboundShipmentDraftFactory.item(productOptionToken = OTHER_PRODUCT_OPTION_TOKEN),
                        FulfillmentInboundShipmentDraftFactory.item(),
                    ),
                ),
            ),
        )

        assertThatThrownBy { FulfillmentInboundShipmentDraftValidator.validate(draft) }
            .isBadRequest("Container 2 lists product option ${PRODUCT_OPTION_TOKEN.id} more than once")
    }

    @Test
    fun `a draft can have up to 10000 items across its containers`() {
        val atLimit = draftWithItemsPerContainer(List(10) { 1_000 })
        val overLimit = draftWithItemsPerContainer(List(10) { 1_000 } + 1)

        assertThatCode { FulfillmentInboundShipmentDraftValidator.validate(atLimit) }.doesNotThrowAnyException()
        assertThatThrownBy { FulfillmentInboundShipmentDraftValidator.validate(overLimit) }
            .isBadRequest("A draft can have at most 10000 items across all containers")
    }

    @Test
    fun `a carrier is rejected only when the draft has no containers`() {
        val withoutCarrier = FulfillmentInboundShipmentDraftFactory.draft(carrier = null, containers = listOf())
        val withCarrier = FulfillmentInboundShipmentDraftFactory.draft(containers = listOf())

        assertThatCode { FulfillmentInboundShipmentDraftValidator.validate(withoutCarrier) }.doesNotThrowAnyException()
        assertThatThrownBy { FulfillmentInboundShipmentDraftValidator.validate(withCarrier) }
            .isBadRequest("A draft needs at least one container to set a carrier")
    }

    @Test
    fun `a container token that is not a live container of the shipment is rejected`() {
        val unknownContainerToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()
        val draft = FulfillmentInboundShipmentDraftFactory.draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(inboundShipmentContainerToken = LIVE_CONTAINER_TOKEN),
                FulfillmentInboundShipmentDraftFactory.container(),
                FulfillmentInboundShipmentDraftFactory.container(inboundShipmentContainerToken = unknownContainerToken),
            ),
        )

        assertThatThrownBy {
            FulfillmentInboundShipmentDraftValidator.validateContainerTokens(draft, setOf(LIVE_CONTAINER_TOKEN))
        }.isBadRequest(
            "Container 3 has token ${unknownContainerToken.id}, which is not a live container of this shipment",
        )
    }

    @Test
    fun `a container token repeated in the draft is rejected where it repeats`() {
        val draft = FulfillmentInboundShipmentDraftFactory.draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(inboundShipmentContainerToken = LIVE_CONTAINER_TOKEN),
                FulfillmentInboundShipmentDraftFactory.container(),
                FulfillmentInboundShipmentDraftFactory.container(inboundShipmentContainerToken = LIVE_CONTAINER_TOKEN),
            ),
        )

        assertThatThrownBy {
            FulfillmentInboundShipmentDraftValidator.validateContainerTokens(draft, setOf(LIVE_CONTAINER_TOKEN))
        }.isBadRequest("Container 3 repeats container token ${LIVE_CONTAINER_TOKEN.id}")
    }

    private fun draftWithItemsPerContainer(itemCounts: List<Int>): FulfillmentInboundShipmentDraft =
        FulfillmentInboundShipmentDraftFactory.draft(
            containers = itemCounts.map { itemCount ->
                FulfillmentInboundShipmentDraftFactory.container(
                    items = List(itemCount) { FulfillmentInboundShipmentDraftFactory.item(productOptionToken = Token.generate()) },
                )
            },
        )
}
