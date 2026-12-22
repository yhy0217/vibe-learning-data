package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.settings.types.ShippingTimeEstimate
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SHIPS_FROM_POSTAL_CODE = "94103"
private const val SHIP_TO_POSTAL_CODE = "10001"
private val ESTIMATE = ShippingTimeEstimate(lowerBoundDays = 3, upperBoundDays = 7)

/**
 * The estimator is stubbed on exact arguments throughout: the mock is strict, so a call with any other
 * ships-from / ships-to / retailer-token combination fails the test rather than silently passing.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ShippingTimeEstimateProducerTest {
    private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()

    private val producer = ShippingTimeEstimateProducer(
        shippingTimeRangeEstimator = shippingTimeRangeEstimator,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id)

    private val shipsFromAddress = Address(postalCode = SHIPS_FROM_POSTAL_CODE, country = "USA")
    private val shipToData = ShippingCostAddressData.fromAddress(
        Address(postalCode = SHIP_TO_POSTAL_CODE, country = "USA"),
    )
    private val brand = Brand(shipsFromAddress = shipsFromAddress)
    private val shipToAddress = RetailerShipToAddress(shipToData)

    @Test
    fun `produces the estimate for the brand ships-from and the resolved ship-to address`() {
        stubEstimate(
            from = ShippingCostAddressData.fromAddress(shipsFromAddress),
            to = shipToData,
            token = retailerToken,
        )

        assertThat(producer.produces(brand, retailer, shipToAddress)).isEqualTo(ESTIMATE)
    }

    @Test
    fun `passes a null ships-from address when the brand has none`() {
        stubEstimate(from = null, to = shipToData, token = retailerToken)

        val result = producer.produces(Brand(shipsFromAddress = null), retailer, shipToAddress)

        assertThat(result).isEqualTo(ESTIMATE)
    }

    @Test
    fun `passes a null retailer token for a session with no retailer`() {
        stubEstimate(
            from = ShippingCostAddressData.fromAddress(shipsFromAddress),
            to = shipToData,
            token = null,
        )

        assertThat(producer.produces(brand, null, shipToAddress)).isEqualTo(ESTIMATE)
    }

    @Test
    fun `passes a null ship-to address when none resolved`() {
        stubEstimate(
            from = ShippingCostAddressData.fromAddress(shipsFromAddress),
            to = null,
            token = retailerToken,
        )

        val result = producer.produces(brand, retailer, RetailerShipToAddress(null))

        assertThat(result).isEqualTo(ESTIMATE)
    }

    private fun stubEstimate(
        from: ShippingCostAddressData?,
        to: ShippingCostAddressData?,
        token: Token<RETAILER>?,
    ) {
        every {
            shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
                address1 = from,
                address2 = to,
                retailerToken = token,
            )
        } returns ESTIMATE
    }
}
