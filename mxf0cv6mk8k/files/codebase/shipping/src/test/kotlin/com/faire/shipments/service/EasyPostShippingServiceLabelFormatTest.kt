package com.faire.shipments.service

import com.faire.address.AddressFixtures.ITALY_ADDRESS_MILAN
import com.faire.address.AddressFixtures.SPAIN_ADDRESS
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.ShippingLabelPreferences.ShippingLabelSize
import com.faire.settings.EasyPostSetting
import com.faire.settings.FakeSettings
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.EasyPostEndShipperIdResolver
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShippingServiceLabelFormatTest {
    private val brandToken = Token.generate<BRAND>()
    private val easyPostClient: EasyPostShippingClient = mockk()
    private val service = EasyPostShippingService(
        shipWithFaireService = mockk<ShipWithFaireService>(),
        easyPostClient = easyPostClient,
        settings = FakeSettings.create(definitions = setOf(EasyPostSetting)),
        transactor = mockk<Transactor>(),
        dbEasyPostEndShipperFactory = mockk<DbEasyPostEndShipper.Factory>(),
        easyPostEndShipperIdResolver = mockk<EasyPostEndShipperIdResolver>(),
        gson = Gson(),
        stringTranslator = NoopStringTranslator(),
        transliterationService = mockk(relaxed = true),
    )

    private val flagOnPreferences = ShippingPreferences(
        labelFormat = EasyPostShippingService.LABEL_FORMAT_PDF,
        labelSize = ShippingLabelSize.SHIPPING_LABEL_SIZE_4X6,
    )

    @Test
    fun `flag off keeps the legacy format, with no label format for non-DHL carriers`() {
        val options = createOrderShipmentOptions(carriers = listOf(carrierAccount(ShipmentCarrier.USPS)))

        assertThat(options.label_format).isNull()
        assertThat(options.label_size).isNull()
    }

    @Test
    fun `flag off keeps the legacy DHL Express PDF override`() {
        val options = createOrderShipmentOptions(
            carriers = listOf(carrierAccount(ShipmentCarrier.DHL_EXPRESS)),
            shippingPreferences = ShippingPreferences(labelSize = ShippingLabelSize.SHIPPING_LABEL_SIZE_4X6),
        )

        assertThat(options.label_format).isEqualTo(EasyPostShippingService.LABEL_FORMAT_PDF)
        assertThat(options.label_size).isEqualTo("4x6")
    }

    @Test
    fun `flag off is not changed by a UPS Ground Saver account`() {
        val withoutDhl = createOrderShipmentOptions(
            carriers = listOf(carrierAccount(ShipmentCarrier.UPS), carrierAccount(ShipmentCarrier.UPS_SUREPOST)),
        )
        val withDhl = createOrderShipmentOptions(
            carriers = listOf(
                carrierAccount(ShipmentCarrier.DHL_EXPRESS),
                carrierAccount(ShipmentCarrier.UPS_SUREPOST),
            ),
        )

        assertThat(withoutDhl.label_format).isNull()
        assertThat(withDhl.label_format).isEqualTo(EasyPostShippingService.LABEL_FORMAT_PDF)
    }

    @Test
    fun `flag on with UPS Ground Saver present requests PNG for all carriers in the request`() {
        val options = createOrderShipmentOptions(
            carriers = listOf(
                carrierAccount(ShipmentCarrier.USPS),
                carrierAccount(ShipmentCarrier.UPS),
                carrierAccount(ShipmentCarrier.FEDEX),
                carrierAccount(ShipmentCarrier.UPS_SUREPOST),
            ),
            shippingPreferences = flagOnPreferences,
        )

        assertThat(options.label_format).isEqualTo(EasyPostShippingService.LABEL_FORMAT_PNG)
        assertThat(options.label_size).isNull()
    }

    @Test
    fun `flag on with UPS Ground Saver absent requests PDF`() {
        val options = createOrderShipmentOptions(
            carriers = listOf(carrierAccount(ShipmentCarrier.UPS), carrierAccount(ShipmentCarrier.FEDEX)),
            shippingPreferences = flagOnPreferences,
        )

        assertThat(options.label_format).isEqualTo(EasyPostShippingService.LABEL_FORMAT_PDF)
        assertThat(options.label_size).isEqualTo("4x6")
    }

    @Test
    fun `flag on does not apply a DHL Express override`() {
        val dhlOnly = createOrderShipmentOptions(
            carriers = listOf(carrierAccount(ShipmentCarrier.DHL_EXPRESS)),
            shippingPreferences = flagOnPreferences,
        )
        val dhlWithUpsGroundSaver = createOrderShipmentOptions(
            carriers = listOf(
                carrierAccount(ShipmentCarrier.DHL_EXPRESS),
                carrierAccount(ShipmentCarrier.UPS_SUREPOST),
            ),
            shippingPreferences = flagOnPreferences,
        )

        assertThat(dhlOnly.label_format).isEqualTo(EasyPostShippingService.LABEL_FORMAT_PDF)
        assertThat(dhlWithUpsGroundSaver.label_format).isEqualTo(EasyPostShippingService.LABEL_FORMAT_PNG)
    }

    private fun createOrderShipmentOptions(
        carriers: List<ShipWithFaireCarrierAccount>,
        shippingPreferences: ShippingPreferences = ShippingPreferences(),
    ): EasyPostShipment.Options {
        val capturedRequests = captureCreateOrderRequests()

        assertThatThrownBy {
            createRates(carriers = carriers, parcelCount = 1, shippingPreferences = shippingPreferences)
        }.isInstanceOf<ShippingServiceException>()

        return capturedRequests.single().order!!.shipments.first().options!!
    }

    private fun captureCreateOrderRequests(): MutableList<EasyPostCreateOrderRequest> {
        val capturedRequests = mutableListOf<EasyPostCreateOrderRequest>()
        every {
            easyPostClient.createOrder(any(), brandToken)
        } answers {
            capturedRequests.add(firstArg())
            throw EasyPostShipmentServiceException(EasyPostShipmentServiceException.Type.UNKNOWN)
        }
        return capturedRequests
    }

    private fun createRates(
        carriers: List<ShipWithFaireCarrierAccount>,
        parcelCount: Int,
        shippingPreferences: ShippingPreferences = ShippingPreferences(),
    ) {
        service.getShippingRates(
            validatedAddresses = validatedAddresses(),
            customsItemData = listOf(),
            parcels = List(parcelCount) { parcel() },
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = null,
            isReturn = false,
            shippingPreferences = shippingPreferences,
            containsAlcohol = false,
            brandToken = brandToken,
            carriers = carriers,
            dtfsBillingAccount = null,
            orderContext = orderShippingContext(),
            userType = EasyPostUserType.PARENT_USER,
        )
    }

    private fun carrierAccount(carrier: ShipmentCarrier): ShipWithFaireCarrierAccount {
        return ShipWithFaireCarrierAccount(
            vendor = ShippingApiVendor.EASYPOST,
            vendorCarrierAccountId = "ca_${carrier.name.lowercase()}",
            carrier = carrier.easyPostName,
        )
    }

    private fun validatedAddresses(): ValidatedAddresses {
        return ValidatedAddresses(
            fromAddress = ExpandedAddress(
                address = ITALY_ADDRESS_MILAN,
                company = "Faire",
                email = null,
                phoneNumber = null,
            ),
            toAddress = ExpandedAddress(
                address = SPAIN_ADDRESS,
                company = "Faire",
                email = null,
                phoneNumber = null,
            ),
        )
    }

    private fun parcel(): Parcel {
        return Parcel(
            dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
            weight = Weight(weightValue = 1.0, weightUnit = MassUnit.POUNDS),
        )
    }

    private fun orderShippingContext(): OrderShippingContext {
        return OrderShippingContext(
            externalReference = "external_reference",
            currency = CurrencyUnit.USD,
            shipperInformation = ShipmentPurchaserInformation(userIdentifier = brandToken.id),
            receiverInformation = ShipmentReceiverInformation(userIdentifier = "r_test", emailAddress = null),
        )
    }
}
