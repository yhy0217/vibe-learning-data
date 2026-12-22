package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.toRetailerProto
import com.faire.proto.layout.LayoutRetailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RETAILER_NAME = "r_name"
private const val COUNTRY_CODE = "US"
private const val CREATED_AT_MILLIS = 1_600_000_000_000L

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutRetailerToRetailerProducerTest {
    private val producer = LayoutRetailerToRetailerProducer()

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `produces converts the replicated retailer into the monolith retailer proto`() {
        val result = producer.produces(
            LayoutRetailer(token = retailerToken.id, name = RETAILER_NAME, countryCode = COUNTRY_CODE),
        )

        with(result!!) {
            assertThat(token).isEqualTo(retailerToken.id)
            assertThat(name).isEqualTo(RETAILER_NAME)
            assertThat(country).isEqualTo(COUNTRY_CODE)
        }
    }

    /**
     * Pins that the field mapping is delegated rather than re-implemented here, so a future field added to
     * `toRetailerProto` is picked up by the PDP graph without touching this producer.
     */
    @Test
    fun `produces delegates the whole mapping to toRetailerProto`() {
        val layoutRetailer = LayoutRetailer(
            token = retailerToken.id,
            name = RETAILER_NAME,
            countryCode = COUNTRY_CODE,
            currencyCode = "USD",
            createdAtMillis = CREATED_AT_MILLIS,
            identityConfirmed = true,
        )

        assertThat(producer.produces(layoutRetailer)).isEqualTo(layoutRetailer.toRetailerProto())
    }

    @Test
    fun `produces null for a session with no retailer`() {
        assertThat(producer.produces(null)).isNull()
    }

    /**
     * The sibling `FreeShippingServiceRetailerProducer` converts the same two types but additionally returns null
     * when `token`, `createdAtMillis`, or `countryCode` is absent, because `PromoCodeRetailer.fromRetailer()`
     * requires them. Copying that here would blank every retailer-dependent PDP section for retailers the monolith
     * serves normally, so this pins that the PDP adapter still converts.
     */
    @Test
    fun `produces a retailer even when the fields the free-shipping adapter guards on are absent`() {
        val result = producer.produces(
            LayoutRetailer(token = null, createdAtMillis = null, countryCode = null, name = RETAILER_NAME),
        )

        assertThat(result).isNotNull()
        assertThat(result!!.name).isEqualTo(RETAILER_NAME)
    }
}
