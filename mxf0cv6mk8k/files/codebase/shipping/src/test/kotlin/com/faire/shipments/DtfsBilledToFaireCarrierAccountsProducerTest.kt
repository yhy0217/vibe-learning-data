package com.faire.shipments

import com.faire.address.AddressFixtures.ITALY_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.DtfBillingAccount
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.DTF_BILLING_ACCOUNTS_BY_DESTINATION
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.producers.CarrierRatesGraph
import com.faire.shipments.producers.DtfsBilledToFaireCarrierAccountsProducer
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DtfsBilledToFaireCarrierAccountsProducerTest {
    private val shipWithFaireService: ShipWithFaireService = mockk()
    private val settings: Settings = mockk()

    private val producer = DtfsBilledToFaireCarrierAccountsProducer(
        shipWithFaireService = shipWithFaireService,
        settings = settings,
    )

    private val fedExAccount = ShipWithFaireCarrierAccount(
        vendorCarrierAccountId = "ca_fedex",
        carrier = ShipmentCarrier.FEDEX.easyPostName,
        allowedFromCountries = listOf(ISO3166Alpha3.USA),
    )
    private val upsAccount = ShipWithFaireCarrierAccount(
        vendorCarrierAccountId = "ca_ups",
        carrier = ShipmentCarrier.UPS.easyPostName,
        allowedFromCountries = listOf(ISO3166Alpha3.USA),
    )
    private val uspsAccount = ShipWithFaireCarrierAccount(
        vendorCarrierAccountId = "ca_usps",
        carrier = ShipmentCarrier.USPS.easyPostName,
        allowedFromCountries = listOf(ISO3166Alpha3.USA),
    )

    @Test
    fun `returns a carrier account for each carrier with a DTFS billing account and a corridor account`() {
        every { settings.get(Country.ITA, DTF_BILLING_ACCOUNTS_BY_DESTINATION) } returns DtfBillingAccount.defaultForEveryDestination
        stubApplicableCarrierAccounts(listOf(fedExAccount, upsAccount, uspsAccount))

        val carrierAccounts = producer.produces(buildInput(dutiesTaxesAndFeesBilledToFaire = true))

        assertThat(carrierAccounts.map { it.carrierAccount }).containsExactly(fedExAccount, upsAccount)
        assertThat(carrierAccounts.map { it.dtfsBillingAccount })
            .containsExactly(DtfBillingAccount.FEDEX_US, DtfBillingAccount.UPS_US)
    }

    @Test
    fun `returns no carrier accounts when DTFS are not billed to Faire`() {
        val carrierAccounts = producer.produces(buildInput(dutiesTaxesAndFeesBilledToFaire = false))

        assertThat(carrierAccounts).isEmpty()
    }

    @Test
    fun `throws when a carrier has multiple accounts for the corridor`() {
        every { settings.get(Country.ITA, DTF_BILLING_ACCOUNTS_BY_DESTINATION) } returns setOf(DtfBillingAccount.FEDEX_US.id)
        stubApplicableCarrierAccounts(listOf(fedExAccount, fedExAccount.copy(vendorCarrierAccountId = "ca_fedex_2")))

        assertThatThrownBy { producer.produces(buildInput(dutiesTaxesAndFeesBilledToFaire = true)) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Multiple accounts for carrier FEDEX")
    }

    private fun stubApplicableCarrierAccounts(carrierAccounts: List<ShipWithFaireCarrierAccount>) {
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
            )
        } returns carrierAccounts
    }

    private fun buildInput(
        dutiesTaxesAndFeesBilledToFaire: Boolean,
    ): CarrierRatesGraph.Input {
        return CarrierRatesGraph.Input(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(address = USA_ADDRESS, company = "test", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(address = ITALY_ADDRESS, company = "test", email = null, phoneNumber = null),
            ),
            customsItemData = listOf(),
            parcels = listOf(),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = null,
            shippingPreferences = ShippingPreferences(),
            containsAlcohol = false,
            brandToken = Token.generate(),
            brandContactEmail = null,
            brandContactName = null,
            orderContext = mockk(relaxed = true),
            dutiesTaxesAndFeesBilledToFaire = dutiesTaxesAndFeesBilledToFaire,
            enableUpsDap = false,
        )
    }
}
