package com.faire.shipments.service

import com.faire.address.AddressFixtures.CANARY_ISLANDS_ADDRESS
import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.iso3166.ISO3166Alpha3.NLD
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.shipping_rates.data.CustomsItemData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostCustomsInfoBuilderTest {
    private val parcelWeight = Weight(weightValue = 5.0, weightUnit = MassUnit.POUNDS)

    @Test
    fun `intra-EU shipment without FedEx has no customs items`() {
        val customsInfo = build(
            customsItemData = listOf(item()),
            from = NETHERLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = false,
        )

        assertThat(customsInfo!!.customs_items).isEmpty()
        assertThat(customsInfo.contents_explanation).isEqualTo("Merchandise")
    }

    @Test
    fun `intra-EU shipment with FedEx and no items gets a placeholder item in the brand currency`() {
        val customsInfo = build(
            customsItemData = listOf(),
            from = NETHERLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = true,
        )

        with(customsInfo!!.customs_items.single()) {
            assertThat(description).isEqualTo("customs_item_description")
            assertThat(hs_tariff_number).isNull()
            assertThat(origin_country).isEqualTo("NL")
            assertThat(quantity).isEqualTo(1f)
            assertThat(weight).isEqualTo(1f)
            assertThat(value_).isEqualTo(0.01f)
            assertThat(currency).isEqualTo("EUR")
        }
    }

    @Test
    fun `intra-EU shipment with FedEx uses the order items and does not require a tariff code`() {
        val customsInfo = build(
            customsItemData = listOf(item(hsTariffNumber = null), item(itemIdentifier = "2", hsTariffNumber = "6912")),
            from = NETHERLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = true,
        )

        assertThat(customsInfo!!.customs_items.map { it.code }).containsExactly("1", "2")
        assertThat(customsInfo.customs_items.map { it.hs_tariff_number }).containsExactly(null, "6912")
    }

    @Test
    fun `intra-EU shipment with FedEx scales item weights down to the first parcel weight`() {
        val customsInfo = build(
            customsItemData = listOf(
                item(weight = Weight(weightValue = 6.0, weightUnit = MassUnit.POUNDS)),
                item(itemIdentifier = "2", weight = Weight(weightValue = 4.0, weightUnit = MassUnit.POUNDS)),
            ),
            from = NETHERLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = true,
        )

        val weights = customsInfo!!.customs_items.map { it.weight!! }
        assertThat(weights.sum()).isLessThanOrEqualTo(5f * 16f)
        assertThat(weights[0]).isGreaterThan(weights[1])
    }

    @Test
    fun `intra-EU shipment with FedEx keeps item weights that fit in the first parcel`() {
        val customsInfo = build(
            customsItemData = listOf(item(weight = Weight(weightValue = 2.0, weightUnit = MassUnit.POUNDS))),
            from = NETHERLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = true,
        )

        assertThat(customsInfo!!.customs_items.single().weight).isEqualTo(32f)
    }

    @Test
    fun `intra-EU shipment with FedEx never scales an item weight down to zero`() {
        val customsInfo = build(
            customsItemData = listOf(
                item(weight = Weight(weightValue = 0.0005, weightUnit = MassUnit.POUNDS)),
                item(itemIdentifier = "2", weight = Weight(weightValue = 10.0, weightUnit = MassUnit.POUNDS)),
            ),
            from = NETHERLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = true,
        )

        assertThat(customsInfo!!.customs_items.map { it.weight!! }).allMatch { it > 0f }
    }

    @Test
    fun `intra-EU shipment with FedEx keeps clamped item weights within the first parcel weight`() {
        val tinyItems = (1..20).map {
            item(itemIdentifier = "$it", weight = Weight(weightValue = 0.0005, weightUnit = MassUnit.POUNDS))
        }
        val heavyItem = item(
            itemIdentifier = "heavy",
            weight = Weight(weightValue = 10.0, weightUnit = MassUnit.POUNDS),
        )
        val customsInfo = build(
            customsItemData = tinyItems + heavyItem,
            from = NETHERLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = true,
        )

        val weights = customsInfo!!.customs_items.map { it.weight!! }
        assertThat(weights).allMatch { it > 0f }
        assertThat(weights.sum()).isLessThanOrEqualTo(5f * 16f)
    }

    @Test
    fun `cross-border shipment outside the EU maps items regardless of FedEx`() {
        for (isFedExAvailable in listOf(true, false)) {
            val customsInfo = build(
                customsItemData = listOf(item()),
                from = NETHERLANDS_ADDRESS,
                to = USA_ADDRESS,
                isFedExAvailable = isFedExAvailable,
            )

            assertThat(customsInfo!!.customs_items.single().hs_tariff_number).isEqualTo("123456")
        }
    }

    @Test
    fun `Canary Islands to EU shipment keeps the items regardless of FedEx`() {
        val customsInfo = build(
            customsItemData = listOf(item()),
            from = CANARY_ISLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = false,
        )

        assertThat(customsInfo!!.customs_items.single().hs_tariff_number).isEqualTo("123456")
    }

    @Test
    fun `Canary Islands to EU shipment with FedEx keeps the declared items unscaled`() {
        val customsInfo = build(
            customsItemData = listOf(item(weight = Weight(weightValue = 10.0, weightUnit = MassUnit.POUNDS))),
            from = CANARY_ISLANDS_ADDRESS,
            to = FRANCE_ADDRESS,
            isFedExAvailable = true,
        )

        with(customsInfo!!.customs_items.single()) {
            assertThat(hs_tariff_number).isEqualTo("123456")
            assertThat(weight).isEqualTo(160f)
        }
    }

    @Test
    fun `shipment outside the EU without items has no customs info even with FedEx`() {
        val customsInfo = build(
            customsItemData = listOf(),
            from = NETHERLANDS_ADDRESS,
            to = USA_ADDRESS,
            isFedExAvailable = true,
        )

        assertThat(customsInfo).isNull()
    }

    @Test
    fun `domestic shipment without items has no customs info even with FedEx`() {
        val customsInfo = build(
            customsItemData = listOf(),
            from = NETHERLANDS_ADDRESS,
            to = NETHERLANDS_ADDRESS,
            isFedExAvailable = true,
        )

        assertThat(customsInfo).isNull()
    }

    private fun build(
        customsItemData: List<CustomsItemData>,
        from: Address,
        to: Address,
        isFedExAvailable: Boolean,
    ): EasyPostCustomsInfo? = EasyPostCustomsInfoBuilder.build(
        customsItemData = customsItemData,
        fromAddress = expanded(from),
        toAddress = expanded(to),
        contentsExplanation = "Merchandise",
        currencyCode = "EUR",
        isFedExAvailable = isFedExAvailable,
        firstParcelWeight = parcelWeight,
    )

    private fun expanded(address: Address): ExpandedAddress =
        ExpandedAddress(address = address, company = "Test", email = null, phoneNumber = null)

    private fun item(
        itemIdentifier: String = "1",
        hsTariffNumber: String? = "123456",
        weight: Weight = Weight(weightValue = 1.0, weightUnit = MassUnit.POUNDS),
    ): CustomsItemData = CustomsItemData(
        description = "Product",
        quantity = 1L,
        value = FaireMoney(amountCents = 10_00L, currency = "EUR"),
        weight = weight,
        hsTariffNumber = hsTariffNumber,
        itemIdentifier = itemIdentifier,
        originCountry = NLD,
    )
}
