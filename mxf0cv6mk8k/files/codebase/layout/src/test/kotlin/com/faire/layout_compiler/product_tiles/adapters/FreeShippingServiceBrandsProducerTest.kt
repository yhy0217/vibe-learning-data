package com.faire.layout_compiler.product_tiles.adapters

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class FreeShippingServiceBrandsProducerTest {
    private val producer = FreeShippingServiceBrandsProducer()

    @Test
    fun `produce converts LayoutBrands to proto Brands with location fields`() {
        val layoutBrand1 = LayoutBrand(
            token = "b_brand1",
            name = "Brand 1",
            shipsFromCountry = "USA",
            basedInCountry = "USA",
        )

        val layoutBrand2 = LayoutBrand(
            token = "b_brand2",
            name = "Brand 2",
            shipsFromCountry = "CAN",
            basedInCountry = "GBR",
        )

        val layoutBrands = listOf(layoutBrand1, layoutBrand2)

        val result = producer.produce(layoutBrands)

        assertThat(result).hasSize(2)

        val brand1 = result.firstOrNull { it.token == "b_brand1" }
        assertThat(brand1).isNotNull()
        assertThat(brand1?.shipsFromCountry).isEqualTo("USA")
        assertThat(brand1?.basedIn).isEqualTo("USA")

        val brand2 = result.firstOrNull { it.token == "b_brand2" }
        assertThat(brand2).isNotNull()
        assertThat(brand2?.shipsFromCountry).isEqualTo("CAN")
        assertThat(brand2?.basedIn).isEqualTo("GBR")
    }

    @Test
    fun `produce handles brands with null location fields`() {
        val layoutBrand = LayoutBrand(
            token = "b_brand1",
            name = "Brand 1",
            shipsFromCountry = null,
            basedInCountry = null,
        )

        val result = producer.produce(listOf(layoutBrand))

        assertThat(result).hasSize(1)
        val brand = result.first()
        assertThat(brand.token).isEqualTo("b_brand1")
        assertThat(brand.shipsFromCountry).isNull()
        assertThat(brand.basedIn).isNull()
    }

    @Test
    fun `produce handles empty brand list`() {
        val result = producer.produce(listOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `produce creates unique proto Brands for each LayoutBrand`() {
        val layoutBrands = listOf(
            LayoutBrand(token = "b_brand1", name = "Brand 1", shipsFromCountry = "USA", basedInCountry = "USA"),
            LayoutBrand(token = "b_brand2", name = "Brand 2", shipsFromCountry = "CAN", basedInCountry = "CAN"),
            LayoutBrand(token = "b_brand3", name = "Brand 3", shipsFromCountry = "GBR", basedInCountry = "GBR"),
        )

        val result = producer.produce(layoutBrands)

        assertThat(result).hasSize(3)
        assertThat(result.map { it.token }).containsExactlyInAnyOrder(
            "b_brand1",
            "b_brand2",
            "b_brand3",
        )
    }

    @Test
    fun `produce handles mixed null and non-null location fields`() {
        val layoutBrands = listOf(
            LayoutBrand(token = "b_brand1", name = "Brand 1", shipsFromCountry = "USA", basedInCountry = null),
            LayoutBrand(token = "b_brand2", name = "Brand 2", shipsFromCountry = null, basedInCountry = "CAN"),
            LayoutBrand(token = "b_brand3", name = "Brand 3", shipsFromCountry = "GBR", basedInCountry = "DEU"),
        )

        val result = producer.produce(layoutBrands)

        assertThat(result).hasSize(3)

        val brand1 = result.firstOrNull { it.token == "b_brand1" }
        assertThat(brand1?.shipsFromCountry).isEqualTo("USA")
        assertThat(brand1?.basedIn).isNull()

        val brand2 = result.firstOrNull { it.token == "b_brand2" }
        assertThat(brand2?.shipsFromCountry).isNull()
        assertThat(brand2?.basedIn).isEqualTo("CAN")

        val brand3 = result.firstOrNull { it.token == "b_brand3" }
        assertThat(brand3?.shipsFromCountry).isEqualTo("GBR")
        assertThat(brand3?.basedIn).isEqualTo("DEU")
    }

    @Test
    fun `produce preserves exact token strings`() {
        val layoutBrand = LayoutBrand(
            token = "b_test_token_123",
            name = "Test Brand",
            shipsFromCountry = "MEX",
            basedInCountry = "MEX",
        )

        val result = producer.produce(listOf(layoutBrand))

        assertThat(result).hasSize(1)
        assertThat(result.first().token).isEqualTo("b_test_token_123")
    }
}
