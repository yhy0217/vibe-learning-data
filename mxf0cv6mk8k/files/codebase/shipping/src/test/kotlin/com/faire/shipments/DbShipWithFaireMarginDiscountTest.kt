package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShippingApiVendor
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DbShipWithFaireMarginDiscountTest {
    @Test
    fun `discountedMarginRate returns proportional margin discount`() {
        val dbShipWithFaireMarginDiscount = createDiscount(costMinor = 1_000, listCostMinor = 1_500, discountedMarginMinor = 250)

        assertThat(dbShipWithFaireMarginDiscount.discountedMarginRate).isEqualTo(0.5)
    }

    @Test
    fun `discountedMarginRate returns zero when list cost has no headroom`() {
        val dbShipWithFaireMarginDiscount = createDiscount(costMinor = 1_000, listCostMinor = 1_000, discountedMarginMinor = 250)

        assertThat(dbShipWithFaireMarginDiscount.discountedMarginRate).isEqualTo(0.0)
    }

    @Test
    fun `discountedMarginRate returns zero when list cost is less than cost`() {
        val dbShipWithFaireMarginDiscount = createDiscount(costMinor = 1_000, listCostMinor = 900, discountedMarginMinor = 250)

        assertThat(dbShipWithFaireMarginDiscount.discountedMarginRate).isEqualTo(0.0)
    }

    @Test
    fun `discountedMarginRate returns zero when discounted margin is negative`() {
        val dbShipWithFaireMarginDiscount = createDiscount(costMinor = 1_000, listCostMinor = 1_500, discountedMarginMinor = -250)

        assertThat(dbShipWithFaireMarginDiscount.discountedMarginRate).isEqualTo(0.0)
    }

    private fun createDiscount(
        costMinor: Long,
        listCostMinor: Long,
        discountedMarginMinor: Long,
    ): DbShipWithFaireMarginDiscount =
        DbShipWithFaireMarginDiscount(
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = "",
            provider = "",
            service = "",
            costMinor = costMinor,
            listCostMinor = listCostMinor,
            originalMarginMinor = 0,
            discountedMarginMinor = discountedMarginMinor,
            currency = CurrencyUnit.USD,
        )
}
