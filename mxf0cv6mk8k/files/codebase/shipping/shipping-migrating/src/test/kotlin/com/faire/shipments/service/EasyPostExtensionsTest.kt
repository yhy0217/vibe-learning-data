package com.faire.shipments.service

import com.faire.address.AddressFixtures.CANARY_ISLANDS_ADDRESS
import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.SPAIN_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_PUERTO_RICO
import com.faire.address.Country
import com.faire.address.abbreviation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toAlpha2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.StateOrProvince
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCustomsItem
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostTaxIdentifier
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.settings.FakeSettings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.shipping_rates.data.CustomsItemData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostExtensionsTest {
    private val settings = FakeSettings.create(definitions = setOf(ShipWithFaireSetting))
    private val transliterationService = object : TransliterationService {
        override fun maybeTransliterateIntoAscii(input: String): String = input
    }

    @Test
    fun `toEasyPostCustomsItem updates custom item weight to 1 if weight is 0`() {
        val inputCustomsItemDataInfo = CustomsItemData(
            description = "Pearl Gemstone Birthday Card",
            quantity = 60L,
            value = FaireMoney(15000, "USD"),
            weight = Weight(0.0, MassUnit.OUNCES),
            hsTariffNumber = "123342",
            itemIdentifier = "oi_9bw98t5739",
            originCountry = ISO3166Alpha3.USA,
        )

        val expectedOutput = EasyPostCustomsItem(
            description = "Pearl Gemstone Birthday Card",
            quantity = 60.0f,
            value_ = 150.0f,
            weight = 1f,
            hs_tariff_number = "123342",
            code = "oi_9bw98t5739",
            origin_country = "US",
        )

        val actualEasyPostOutput = inputCustomsItemDataInfo.toEasyPostCustomsItem()
        with(actualEasyPostOutput) {
            assertThat(description).isEqualTo(expectedOutput.description)
            assertThat(quantity).isEqualTo(expectedOutput.quantity)
            assertThat(value_).isEqualTo(expectedOutput.value_)
            assertThat(weight).isEqualTo(expectedOutput.weight)
            assertThat(hs_tariff_number).isEqualTo(expectedOutput.hs_tariff_number)
            assertThat(code).isEqualTo(expectedOutput.code)
        }
    }

    @Test
    fun `toEasyPostAddress updates Canary Islands country code from ESP to IC for DHL`() {
        val expandedAddress = ExpandedAddress(
            address = CANARY_ISLANDS_ADDRESS,
            company = "Test Company",
            phoneNumber = null,
            email = null,
        )

        val easypostAddress = expandedAddress.toEasyPostAddress(
            settings,
            isDhlExpressAvailable = true,
            includeTaxId = false,
            transliterationService = transliterationService,
        )

        with(easypostAddress) {
            assertThat(street1).isEqualTo(CANARY_ISLANDS_ADDRESS.address1)
            assertThat(city).isEqualTo(CANARY_ISLANDS_ADDRESS.city)
            assertThat(zip).isEqualTo(CANARY_ISLANDS_ADDRESS.postalCode)
            assertThat(country).isEqualTo("IC")
        }
    }

    @Test
    fun `toEasyPostAddress does not update Spain country code from ESP to IC for DHL`() {
        val expandedAddress = ExpandedAddress(
            address = SPAIN_ADDRESS,
            company = "Test Company",
            phoneNumber = null,
            email = null,
        )

        val easypostAddress = expandedAddress.toEasyPostAddress(
            settings,
            isDhlExpressAvailable = true,
            includeTaxId = false,
            transliterationService = transliterationService,
        )

        with(easypostAddress) {
            assertThat(street1).isEqualTo(SPAIN_ADDRESS.address1)
            assertThat(city).isEqualTo(SPAIN_ADDRESS.city)
            assertThat(zip).isEqualTo(SPAIN_ADDRESS.postalCode)
            assertThat(country).isEqualTo(Country.fromIsoCode(SPAIN_ADDRESS.country)!!.iso3166alpha2.name)
        }
    }

    @Test
    fun `toEasyPostAddress does not update unrelated country code to IC for DHL`() {
        val expandedAddress = ExpandedAddress(
            address = USA_ADDRESS,
            company = "Test Company",
            phoneNumber = null,
            email = null,
        )

        val easypostAddress = expandedAddress.toEasyPostAddress(
            settings,
            isDhlExpressAvailable = true,
            includeTaxId = false,
            transliterationService = transliterationService,
        )

        with(easypostAddress) {
            assertThat(street1).isEqualTo(USA_ADDRESS.address1)
            assertThat(city).isEqualTo(USA_ADDRESS.city)
            assertThat(zip).isEqualTo(USA_ADDRESS.postalCode)
            assertThat(country).isEqualTo(Country.fromIsoCode(USA_ADDRESS.country)!!.iso3166alpha2.name)
        }
    }

    @Test
    fun `toEasyPostAddress truncates phone numbers to the last 10 decimal digits for Puerto Rican addresses`() {
        val expandedAddress = ExpandedAddress(
            address = USA_ADDRESS_PUERTO_RICO,
            company = "Test Company",
            phoneNumber = "+1 787-782-1234",
            email = null,
        )

        val easyPostAddress = expandedAddress.toEasyPostAddress(
            settings = settings,
            isDhlExpressAvailable = false,
            includeTaxId = false,
            transliterationService = transliterationService,
        )

        assertThat(easyPostAddress.phone).isEqualTo("7877821234")
    }

    @Test
    fun `toEasyPostAddress does not truncate phone numbers for non-Puerto Rican addresses`() {
        val expandedAddress = ExpandedAddress(
            address = FRANCE_ADDRESS,
            company = "Test Company",
            phoneNumber = "+1 787-782-1234",
            email = null,
        )

        val easyPostAddress = expandedAddress.toEasyPostAddress(
            settings = settings,
            isDhlExpressAvailable = false,
            includeTaxId = false,
            transliterationService = transliterationService,
        )

        assertThat(easyPostAddress.phone).isEqualTo("+1 787-782-1234")
    }

    @Test
    fun `toEasyPostAddress uses stateOrProvince field if state is null`() {
        val expandedAddress = ExpandedAddress(
            address = FRANCE_ADDRESS.copy(state = null, stateOrProvince = StateOrProvince.FRA_IDF),
            company = "Test Company",
            phoneNumber = "+1 787-782-1234",
            email = null,
        )

        val easyPostAddress = expandedAddress.toEasyPostAddress(
            settings = settings,
            isDhlExpressAvailable = false,
            includeTaxId = false,
            transliterationService = transliterationService,
        )

        assertThat(easyPostAddress.state).isEqualTo(StateOrProvince.FRA_IDF.abbreviation)
    }

    @Test
    fun `toEasyPostAddress uses address phone number and fallback to root (brand or retailer) phone number`() {
        val phoneNumber = "+1 787-782-1234"
        val expandedAddressWithAddressPhoneNumber = ExpandedAddress(
            address = USA_ADDRESS.copy(phoneNumber = phoneNumber),
            company = "Test Company",
            phoneNumber = "other phone number",
            email = null,
        )
        val expandedAddressWithRootPhoneNumber = ExpandedAddress(
            address = USA_ADDRESS.copy(phoneNumber = null),
            company = "Test Company",
            phoneNumber = phoneNumber,
            email = null,
        )

        val easyPostAddressWithAddressPhoneNumber = expandedAddressWithAddressPhoneNumber.toEasyPostAddress(
            settings = settings,
            isDhlExpressAvailable = false,
            includeTaxId = false,
            transliterationService = transliterationService,
        )
        val easyPostAddressWithRootPhoneNumber = expandedAddressWithRootPhoneNumber.toEasyPostAddress(
            settings = settings,
            isDhlExpressAvailable = false,
            includeTaxId = false,
            transliterationService = transliterationService,
        )

        assertThat(easyPostAddressWithAddressPhoneNumber.phone).isEqualTo(phoneNumber)
        assertThat(easyPostAddressWithRootPhoneNumber.phone).isEqualTo(phoneNumber)
    }

    @Test
    fun `getTaxIdentifiers creates EasyPostTaxIdentifier`() {
        val expandedAddress = ExpandedAddress(
            address = USA_ADDRESS_PUERTO_RICO,
            company = "",
            phoneNumber = "",
            email = null,
            vat = "id",
        )

        val taxIdentifiers = expandedAddress.getTaxIdentifiers(
            entity = EasyPostTaxIdentifier.Entity.SENDER,
            enabledTaxIdTypes = listOf(EasyPostTaxIdentifier.TaxIdType.VAT),
        )

        assertThat(taxIdentifiers).isNotEmpty()
        with(taxIdentifiers.first()) {
            assertThat(this.tax_id).isEqualTo(expandedAddress.vat)
            assertThat(this.tax_id_type).isEqualTo(EasyPostTaxIdentifier.TaxIdType.VAT)
            assertThat(this.entity).isEqualTo(EasyPostTaxIdentifier.Entity.SENDER)
            assertThat(this.issuing_country).isEqualTo(expandedAddress.countryCode.toAlpha2().name)
        }
    }

    @Test
    fun `getTaxIdentifiers removes Swiss MWST only from VAT`() {
        val expandedAddress = ExpandedAddress(
            address = FRANCE_ADDRESS.copy(country = "CH"),
            company = "",
            phoneNumber = null,
            email = null,
            vat = "CHE-419.095.453 MWST",
            eori = "CHE-419.095.453 MWST",
            gst = "CHE-419.095.453 MWST",
        )

        val taxIdentifiers = expandedAddress.getTaxIdentifiers(
            entity = EasyPostTaxIdentifier.Entity.RECEIVER,
            enabledTaxIdTypes = listOf(
                EasyPostTaxIdentifier.TaxIdType.VAT,
                EasyPostTaxIdentifier.TaxIdType.EORI,
                EasyPostTaxIdentifier.TaxIdType.GST,
            ),
        )

        assertThat(taxIdentifiers.associate { it.tax_id_type to it.tax_id }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                EasyPostTaxIdentifier.TaxIdType.VAT to "CHE419095453",
                EasyPostTaxIdentifier.TaxIdType.EORI to "CHE419095453MWST",
                EasyPostTaxIdentifier.TaxIdType.GST to "CHE419095453MWST",
            ),
        )
        assertThat(expandedAddress.vat).isEqualTo("CHE-419.095.453 MWST")
    }

    @Test
    fun `getTaxIdentifiers does not include blank tax identifiers`() {
        val expandedAddress = ExpandedAddress(
            address = USA_ADDRESS_PUERTO_RICO,
            company = "",
            phoneNumber = "",
            email = null,
            vat = "",
        )

        val taxIdentifiers = expandedAddress.getTaxIdentifiers(
            entity = EasyPostTaxIdentifier.Entity.SENDER,
            enabledTaxIdTypes = listOf(EasyPostTaxIdentifier.TaxIdType.VAT),
        )

        assertThat(taxIdentifiers).isEmpty()
    }

    @Test
    fun `redactForLogging removes PII from EasyPostOrder in logs`() {
        val order = EasyPostOrder(
            fromAddress = EasyPostAddress(
                name = "John Doe",
                street1 = "123 Main St",
                email = "test@faire.com",
                phone = "+1-415-555-1234",
                company = "Faire Test Company",
                country = "US",
            ),
            toAddress = EasyPostAddress(
                name = "Jane Smith",
                street1 = "456 Rue de Test",
                email = "customer@example.fr",
                phone = "+33-1-23-45-67-89",
                company = "French Test Company",
                country = "FR",
            ),
        )

        val redacted = order.redactForLogging()

        with(redacted.fromAddress!!) {
            assertThat(name).isNull()
            assertThat(street1).isNull()
            assertThat(email).isNull()
            assertThat(phone).isNull()
            assertThat(company).isNull()
            assertThat(country).isEqualTo("US")
        }
        with(redacted.toAddress!!) {
            assertThat(name).isNull()
            assertThat(street1).isNull()
            assertThat(email).isNull()
            assertThat(phone).isNull()
            assertThat(company).isNull()
            assertThat(country).isEqualTo("FR")
        }
    }
}
