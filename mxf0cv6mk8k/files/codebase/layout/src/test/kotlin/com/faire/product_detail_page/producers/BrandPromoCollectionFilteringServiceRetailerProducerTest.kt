package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Membership
import com.faire.proto.layout.LayoutRetailer
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandPromoCollectionFilteringServiceRetailerProducerTest {

    private val producer = BrandPromoCollectionFilteringServiceRetailerProducer()

    private val retailerToken = "r_retailer".toToken<RETAILER>()

    @Test
    fun `produces maps the retailer token country and currency`() {
        val retailer = LayoutRetailer(
            token = retailerToken.id,
            countryCode = "USA",
            currencyCode = "USD",
        )

        val result = producer.produces(retailer)!!

        with(result) {
            assertThat(token).isEqualTo(retailerToken)
            assertThat(country).isEqualTo(Country.USA)
            assertThat(currency).isEqualTo(CurrencyUnit.USD)
            assertThat(isInsiderRetailer).isFalse()
        }
    }

    @Test
    fun `produces marks the retailer as insider when the latest membership is active`() {
        val retailer = LayoutRetailer(
            token = retailerToken.id,
            countryCode = "USA",
            currencyCode = "USD",
            latestMembershipState = Membership.State.ACTIVE,
        )

        assertThat(producer.produces(retailer)?.isInsiderRetailer).isTrue()
    }

    @Test
    fun `produces returns null when there is no retailer`() {
        assertThat(producer.produces(null)).isNull()
    }
}
