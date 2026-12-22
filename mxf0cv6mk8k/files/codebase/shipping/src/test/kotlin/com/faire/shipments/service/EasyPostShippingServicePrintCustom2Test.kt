package com.faire.shipments.service

import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.settings.EasyPostSetting
import com.faire.settings.FakeSettings
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.EasyPostEndShipperIdResolver
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShippingServicePrintCustom2Test {
    private val stringTranslator = mockk<StringTranslator>()
    private val service = EasyPostShippingService(
        shipWithFaireService = mockk<ShipWithFaireService>(),
        easyPostClient = mockk<EasyPostShippingClient>(),
        settings = FakeSettings.create(definitions = setOf(EasyPostSetting)),
        transactor = mockk<Transactor>(),
        dbEasyPostEndShipperFactory = mockk<DbEasyPostEndShipper.Factory>(),
        easyPostEndShipperIdResolver = mockk<EasyPostEndShipperIdResolver>(),
        gson = Gson(),
        stringTranslator = stringTranslator,
        transliterationService = mockk(relaxed = true),
    )

    private val parcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 1.0, weightUnit = MassUnit.POUNDS),
    )

    @BeforeEach
    fun stubOrderNumberPrefix() {
        every {
            stringTranslator.get(key = "shipping.easy_post.order_number_prefix", formatArgs = anyVararg())
        } answers {
            "Order #${secondArg<Array<Any?>>().single()}"
        }
    }

    @Test
    fun `getEasyPostShipments sets print_custom_2 to Order # plus the invoice number`() {
        val easyPostShipments = service.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel),
            shippingPreferences = ShippingPreferences(),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            contentDescription = null,
            includeLicenseNumber = false,
            includeFederalTaxId = false,
            containsAlcohol = false,
            endShipperId = null,
            isDhlExpressAvailable = false,
            isUpsGroundSaverAvailable = false,
            isFedExAvailable = false,
            retailerOwnerEmail = null,
            dtfsBillingAccount = null,
        )

        assertThat(easyPostShipments.single().options!!.print_custom_2).isEqualTo("Order #12345")
    }

    @Test
    fun `getEasyPostShipments sets print_custom_2 to Order #Unknown when invoice number is missing`() {
        val easyPostShipments = service.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel),
            shippingPreferences = ShippingPreferences(),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = null,
            contentDescription = null,
            includeLicenseNumber = false,
            includeFederalTaxId = false,
            containsAlcohol = false,
            endShipperId = null,
            isDhlExpressAvailable = false,
            isUpsGroundSaverAvailable = false,
            isFedExAvailable = false,
            retailerOwnerEmail = null,
            dtfsBillingAccount = null,
        )

        assertThat(easyPostShipments.single().options!!.print_custom_2).isEqualTo("Order #Unknown")
    }
}
