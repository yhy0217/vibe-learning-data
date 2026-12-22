package com.faire.carts.v2.cart_summary

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProtoOrderResult
import com.faire.proto.iso3166.ISO3166Alpha3
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class CartSummaryRpcDestinationCountryProducerTest {
    private val producer = CartSummaryRpcDestinationCountryProducer()

    @Test
    fun `reads the destination country off the reply`() {
        assertThat(producer.produce(ProtoOrderResult(destinationCountry = ISO3166Alpha3.DEU))).isEqualTo(Country.DEU)
    }

    @Test
    fun `is null when the reply has no destination country`() {
        assertThat(producer.produce(ProtoOrderResult())).isNull()
    }
}
