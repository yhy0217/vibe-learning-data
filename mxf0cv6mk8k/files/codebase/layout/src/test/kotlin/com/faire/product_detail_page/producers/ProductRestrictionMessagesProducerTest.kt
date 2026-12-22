package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.restricted_products.CoreRetailerRestrictionDisclaimerGenerator
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductRestrictionMessagesProducerTest {

    private val coreRetailerRestrictionDisclaimerGenerator = mockk<CoreRetailerRestrictionDisclaimerGenerator>()

    private val producer = ProductRestrictionMessagesProducer(coreRetailerRestrictionDisclaimerGenerator)

    private val taxonomyType = TaxonomyType(token = "tt_test_taxonomy_type")
    private val product = Product(token = "p_test_product", taxonomyType = taxonomyType)
    private val message = InformationMessage(text = "This product is restricted in your country")

    @Test
    fun `produces no message when the retailer country is unknown`() {
        assertThat(produce(retailerCountry = null)).isNull()
    }

    @Test
    fun `produces the restriction message for the retailer country`() {
        stubMessage(fromCountry = Country.USA, message = message)

        assertThat(produce()).isEqualTo(message)
    }

    @Test
    fun `produces no message when the product carries no restriction`() {
        stubMessage(fromCountry = Country.USA, message = null)

        assertThat(produce()).isNull()
    }

    @Test
    fun `resolves a ship-from country given as a long name rather than an ISO code`() {
        stubMessage(fromCountry = Country.USA, message = message)

        assertThat(produce(brand = Brand(shipsFromCountry = "United States"))).isEqualTo(message)
    }

    @Test
    fun `still looks up a restriction when the brand has no ship-from country`() {
        stubMessage(fromCountry = null, message = message)

        assertThat(produce(brand = Brand())).isEqualTo(message)
    }

    private fun stubMessage(fromCountry: Country?, message: InformationMessage?) {
        every {
            coreRetailerRestrictionDisclaimerGenerator.getInformationMessage(
                fromCountry = fromCountry,
                toCountry = Country.CAN,
                taxonomyType = taxonomyType,
            )
        } returns message
    }

    private fun produce(
        brand: Brand = Brand(shipsFromCountry = "US"),
        retailerCountry: Country? = Country.CAN,
    ): InformationMessage? = producer.produces(brand = brand, product = product, retailerCountry = retailerCountry)
}
