package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.PlainShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.proto.data.Brand
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Retailer
import com.faire.proto.data.UserTranslatedString
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ImportShipmentInfoContextProducerTest {
    private val layoutImportShipmentInfoGenerator = mockk<LayoutImportShipmentInfoGenerator>()
    private val producer = ImportShipmentInfoContextProducer(layoutImportShipmentInfoGenerator)

    private val brand = Brand(token = BRAND_TOKEN.id)
    private val retailer = Retailer(token = RETAILER_TOKEN.id, country = "FRA")

    private val context = PlainShipsFromContext(
        shipsFromCountry = Country.ITA,
        dutyStatus = ShipmentDuties.DUTIES,
    )

    @Test
    fun `produces the context the generator resolves for the product`() {
        stubGenerator(productToken = PRODUCT_TOKEN, retailer = retailer)

        assertThat(producer.produces(brand, retailer, baseProductData())).isEqualTo(context)
    }

    // The generator treats a null token as not-USMCA-certifiable, so a product carrying none must reach it as
    // null rather than throwing or being substituted.
    @Test
    fun `passes a null product token through when the product carries none`() {
        stubGenerator(productToken = null, retailer = retailer)

        assertThat(producer.produces(brand, retailer, baseProductData(token = null))).isEqualTo(context)
    }

    // Duty status for a logged-out session is the generator's call, not this producer's, so the null retailer is
    // forwarded rather than short-circuited to a no-duties context here.
    @Test
    fun `forwards a null retailer for a logged-out session`() {
        stubGenerator(productToken = PRODUCT_TOKEN, retailer = null)

        assertThat(producer.produces(brand, retailer = null, baseProductData = baseProductData()))
            .isEqualTo(context)
    }

    private fun stubGenerator(productToken: Token<PRODUCT>?, retailer: Retailer?) {
        every {
            layoutImportShipmentInfoGenerator.getProductPageShipsFromContext(
                retailer = retailer,
                brand = brand,
                productToken = productToken,
            )
        } returns context
    }

    private fun baseProductData(
        token: String? = PRODUCT_TOKEN.id,
    ): BaseProductProducer.BaseProductData = BaseProductProducer.BaseProductData(
        product = LayoutProduct(token = token, options = listOf()),
        userTranslatedProductName = UserTranslatedString(),
        productMadeIn = Country.ITA,
    )
}
