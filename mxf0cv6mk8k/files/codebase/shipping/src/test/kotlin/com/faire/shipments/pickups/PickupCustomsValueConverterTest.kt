package com.faire.shipments.pickups

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.MoneyChanger
import com.faire.proto.data.FaireMoney
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class PickupCustomsValueConverterTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val moneyChanger: MoneyChanger = mockk()
    private val scheduledPickupService = RealScheduledPickupService(
        easyPostServiceApi = mockk(),
        pickupApiClients = mapOf(),
        scheduledPickupFactory = mockk(),
        moneyChanger = moneyChanger,
        scheduledPickupMetrics = mockk(),
        wireAdapter = mockk(),
        transactor = mockk(),
        clock = mockk(),
        gson = Gson(),
        scheduledPickupShipmentFactory = mockk(),
        outgoingEmailSender = mockk(),
        globalLock = mockk(),
    )

    @Test
    fun `converts customs value to pickup country default currency`() {
        every { moneyChanger.convert(EUR_CUSTOMS_VALUE, USD) } returns USD_CUSTOMS_VALUE

        val convertedCustomsValue = scheduledPickupService.convertCustomsValueForPickup(
            customsValue = EUR_CUSTOMS_VALUE,
            pickupAddress = USA_ADDRESS,
        )

        assertThat(convertedCustomsValue).isEqualTo(USD_CUSTOMS_VALUE)
        verify(exactly = 1) { moneyChanger.convert(EUR_CUSTOMS_VALUE, USD) }
    }

    @Test
    fun `converts customs value to non-US pickup country default currency`() {
        every { moneyChanger.convert(EUR_CUSTOMS_VALUE, CAD) } returns CAD_CUSTOMS_VALUE

        val convertedCustomsValue = scheduledPickupService.convertCustomsValueForPickup(
            customsValue = EUR_CUSTOMS_VALUE,
            pickupAddress = CANADA_ADDRESS,
        )

        assertThat(convertedCustomsValue).isEqualTo(CAD_CUSTOMS_VALUE)
        verify(exactly = 1) { moneyChanger.convert(EUR_CUSTOMS_VALUE, CAD) }
    }

    @Test
    fun `keeps null customs value`() {
        val convertedCustomsValue = scheduledPickupService.convertCustomsValueForPickup(
            customsValue = null,
            pickupAddress = USA_ADDRESS,
        )

        assertThat(convertedCustomsValue).isNull()
        verify(exactly = 0) { moneyChanger.convert(any(), any()) }
    }
}

private val EUR_CUSTOMS_VALUE: FaireMoney = moneyOf(1_00L, EUR)
private val USD_CUSTOMS_VALUE: FaireMoney = moneyOf(1_10L, USD)
private val CAD_CUSTOMS_VALUE: FaireMoney = moneyOf(1_50L, CAD)
