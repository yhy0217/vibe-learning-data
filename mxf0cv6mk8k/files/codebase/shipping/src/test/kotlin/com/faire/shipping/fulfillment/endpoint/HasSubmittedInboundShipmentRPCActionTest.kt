package com.faire.shipping.fulfillment.endpoint

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentSubmissionChecker
import com.faire.shipping.proto.HasSubmittedInboundShipmentRpcRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class HasSubmittedInboundShipmentRPCActionTest {
    @Test
    fun `maps each brand token to its submission result`() {
        val submittedBrand = Token.generate<BRAND>()
        val draftOnlyBrand = Token.generate<BRAND>()
        val checker = mockk<FulfillmentInboundShipmentSubmissionChecker> {
            every { hasSubmittedInboundShipment(submittedBrand) } returns true
            every { hasSubmittedInboundShipment(draftOnlyBrand) } returns false
        }
        val action = HasSubmittedInboundShipmentRPCAction(checker)

        assertThat(
            action.HasSubmittedInboundShipment(HasSubmittedInboundShipmentRpcRequest(brandToken = submittedBrand.id))
                .hasSubmittedInboundShipment,
        ).isTrue()
        assertThat(
            action.HasSubmittedInboundShipment(HasSubmittedInboundShipmentRpcRequest(brandToken = draftOnlyBrand.id))
                .hasSubmittedInboundShipment,
        ).isFalse()
    }
}
