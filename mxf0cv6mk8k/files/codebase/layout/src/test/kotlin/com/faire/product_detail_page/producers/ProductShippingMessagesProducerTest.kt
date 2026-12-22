package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductShippingMessagesProducerTest {
    private val layoutImportShipmentInfoGenerator = mockk<LayoutImportShipmentInfoGenerator>()
    private val producer = ProductShippingMessagesProducer(layoutImportShipmentInfoGenerator)

    private val brand = Brand(token = BRAND_TOKEN.id)
    private val retailer = Retailer(token = RETAILER_TOKEN.id, country = "FRA")

    private val messages = listOf(
        InformationMessage(
            style = InformationMessage.Style.REGULAR,
            text = "Duties included",
            type = InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO,
        ),
    )

    // Stubbed on the exact arguments rather than `any()`, so this also pins `isGeneratingInfoText = true`: a
    // producer passing false leaves the call unstubbed and fails. That flag flips three of the four branches the
    // generator would otherwise take, so it is the one argument worth failing on.
    @Test
    fun `produces the shipping and duties messages the generator returns`() {
        stubGenerator(retailer)

        assertThat(producer.produces(retailer, brand)).isEqualTo(messages)
    }

    // The monolith forwards a null retailer rather than short-circuiting, and the generator is what returns an
    // empty list for one. A sibling producer (ProductFreeReturnsMessageProducer) does short-circuit on a null
    // retailer, so this pins that this one does not acquire the same guard.
    @Test
    fun `forwards a null retailer to the generator rather than short-circuiting`() {
        stubGenerator(retailer = null)

        assertThat(producer.produces(retailer = null, brand = brand)).isEqualTo(messages)
    }

    // Stubs the call exactly as production makes it, leaving `textColor` and `useSmallPromo` to their defaults so
    // both sides resolve them the same way.
    private fun stubGenerator(retailer: Retailer?) {
        every {
            layoutImportShipmentInfoGenerator.getShippingAndDutiesMessages(
                retailer = retailer,
                brand = brand,
                isGeneratingInfoText = true,
            )
        } returns messages
    }
}
