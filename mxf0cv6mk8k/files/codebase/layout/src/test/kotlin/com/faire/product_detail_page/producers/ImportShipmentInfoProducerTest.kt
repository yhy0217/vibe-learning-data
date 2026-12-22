package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.LinkedShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.PlainShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.UserTranslatedString
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ImportShipmentInfoProducerTest {
    private val layoutImportShipmentInfoGenerator = mockk<LayoutImportShipmentInfoGenerator>()
    private val producer = ImportShipmentInfoProducer(layoutImportShipmentInfoGenerator)

    private val shipsFromInfo = ProductPageShipsFromInfo(
        message = InformationMessage(text = "Ships from Italy"),
        dutyStatus = ShipmentDuties.DUTIES,
    )

    @Test
    fun `produces the info the generator renders from the resolved context`() {
        val context = PlainShipsFromContext(
            shipsFromCountry = Country.ITA,
            dutyStatus = ShipmentDuties.DUTIES,
        )
        stubGenerator(context, madeInCountry = Country.ITA)

        assertThat(producer.produces(context, baseProductData(madeInCountry = Country.ITA)))
            .isEqualTo(shipsFromInfo)
    }

    // The linked variant carries the help link, and the producer must hand the context over intact rather than
    // rebuilding it -- rebuilding would drop the link that the tariff copy renders.
    @Test
    fun `passes a linked context through intact`() {
        val context = LinkedShipsFromContext(
            shipsFromCountry = Country.CHN,
            dutyStatus = ShipmentDuties.USA_DUTIES,
            helpLink = "https://faire.com/support/tariffs",
        )
        stubGenerator(context, madeInCountry = Country.CHN)

        assertThat(producer.produces(context, baseProductData(madeInCountry = Country.CHN)))
            .isEqualTo(shipsFromInfo)
    }

    // madeInCountry is the producer's only own contribution, and it is nullable, so a product with none must
    // reach the generator as null rather than being defaulted to the ships-from country.
    @Test
    fun `passes a null made-in country through`() {
        val context = PlainShipsFromContext(
            shipsFromCountry = Country.ITA,
            dutyStatus = ShipmentDuties.NO_DUTIES,
        )
        stubGenerator(context, madeInCountry = null)

        assertThat(producer.produces(context, baseProductData(madeInCountry = null)))
            .isEqualTo(shipsFromInfo)
    }

    // Stubbed on exact arguments rather than any(), so handing the generator the wrong context or defaulting
    // madeInCountry leaves the call unstubbed and fails.
    private fun stubGenerator(context: ProductPageShipsFromContext, madeInCountry: Country?) {
        every {
            layoutImportShipmentInfoGenerator.generateForProductPage(
                context = context,
                madeInCountry = madeInCountry,
            )
        } returns shipsFromInfo
    }

    private fun baseProductData(
        madeInCountry: Country?,
    ): BaseProductProducer.BaseProductData = BaseProductProducer.BaseProductData(
        product = LayoutProduct(token = "p_1", options = listOf()),
        userTranslatedProductName = UserTranslatedString(),
        productMadeIn = madeInCountry,
    )
}
