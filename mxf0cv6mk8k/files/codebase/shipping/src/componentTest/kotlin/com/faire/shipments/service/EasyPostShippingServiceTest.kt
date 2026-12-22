package com.faire.shipments.service

import com.faire.address.AddressFixtures.AUSTRALIA_ADDRESS
import com.faire.address.AddressFixtures.CANARY_ISLANDS_ADDRESS
import com.faire.address.AddressFixtures.CYPRUS_SPECIAL_CHARS_ADDRESS
import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.GREECE_SPECIAL_CHARS_ADDRESS
import com.faire.address.AddressFixtures.NEW_ZEALAND_ADDRESS
import com.faire.address.AddressFixtures.SPAIN_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS_NORTH_IRELAND
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_TEXAS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.email.EmailAddress
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SimpleTestTransactor
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostShipment.Options.Incoterms
import com.faire.proto.easypost.EasyPostShipment.Options.Notification
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.ShippingLabelPreferences
import com.faire.proto.shipping.api.ShippingLabelPreferences.ShippingLabelSize.SHIPPING_LABEL_SIZE_4X6
import com.faire.proto.shipping.api.ShippingLabelPreferences.ShippingLabelSize.SHIPPING_LABEL_SIZE_8X11
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.DtfBillingAccount
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.service.EasyPostShippingService.Companion.CONTENT_DESCRIPTION_CHARACTER_LIMIT
import com.faire.shipments.ship_with_faire.RealShipWithFaireService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.EasyPostEndShipperQueries
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.modules.FakeEasyPostModule
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RETAILER_OWNER_EMAIL = "retailer@business.com"
private const val EASYPOST_FAIRE_TO_EMAIL = "shipping-notifications@faire.com"
private val RETAILER_EMAIL_NOTIFICATION = Notification(
    method = "EMAIL",
    destination = RETAILER_OWNER_EMAIL,
)
private val FAIRE_EMAIL_NOTIFICATION = Notification(
    method = "EMAIL",
    destination = EASYPOST_FAIRE_TO_EMAIL,
)

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class EasyPostShippingServiceTest {
    private val writeSession = mockk<WriteSession>(relaxed = true)

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(FakeEasyPostModule)
            install(TestClockModule())
            install(NoopStringTranslatorModule)
            bind<Transactor>().toInstance(SimpleTestTransactor(writeSession))
            bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<ShipWithFaireService>().to<RealShipWithFaireService>()
            bind<EasyPostShippingClient>().to<RealEasyPostShippingClient>()
            bind<UpsDapCarrierAccountService>().toInstance(mockk(relaxed = true))
            bind<ShippingRateService>().to<EasyPostShippingService>()
            bind<TransliterationService>().to<RealTransliterationService>()
        }
    }

    @Inject
    private lateinit var easyPostShippingService: EasyPostShippingService

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    private val brandToken = Token.generate<BRAND>()

    private val parcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 122.0, weightUnit = MassUnit.POUNDS),
    )

    @BeforeEach
    fun setup() {
        every { writeSession.save(any<DbEasyPostEndShipper>()) } answers { firstArg() }
        mockkObject(EasyPostEndShipperQueries)
        every {
            EasyPostEndShipperQueries.findEndShipperIdByBrand(any(), any())
        } returns null
        every {
            EasyPostEndShipperQueries.findEndShipperIdByBrandAndAddress(any(), any(), any())
        } returns null
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(EasyPostEndShipperQueries)
    }

    @Test
    fun `getShippingRates calls easypost with tax id correctly for Cayman Islands with DHL as carrier`() {
        val carriers = listOf(
            ShipWithFaireCarrierAccount(
                carrier = ShipmentCarrier.DHL_EXPRESS.easyPostName,
                vendor = ShippingApiVendor.EASYPOST,
            ),
        )
        val vatId = "123"

        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(address = USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    address = CANARY_ISLANDS_ADDRESS,
                    company = "Faire",
                    email = null,
                    phoneNumber = null,
                    vat = vatId,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            carriers = carriers,
        )

        val easyPostRequestToAddress = easyPostServiceApi.lastCreateOrderRequest?.order?.toAddress
        assertThat(easyPostRequestToAddress?.country).isEqualTo("IC")
        assertThat(easyPostRequestToAddress?.federal_tax_id).isEqualTo(vatId)
    }

    @Test
    fun `getShippingRates transliterates non-ASCII characters`() {
        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(
                    CYPRUS_SPECIAL_CHARS_ADDRESS,
                    company = "Faire",
                    email = null,
                    phoneNumber = null,
                ),
                toAddress = ExpandedAddress(
                    GREECE_SPECIAL_CHARS_ADDRESS,
                    company = "Faire",
                    email = null,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.GBP,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
            carriers = listOf(
                ShipWithFaireCarrierAccount(
                    carrier = ShipmentCarrier.FEDEX.easyPostName,
                    vendor = ShippingApiVendor.EASYPOST,
                ),
            ),
        )

        val easyPostRequestToAddress = easyPostServiceApi.lastCreateOrderRequest?.order?.toAddress
        assertThat(easyPostRequestToAddress!!.street1).isEqualTo("Odos 28es Oktobriou 115")
        assertThat(easyPostRequestToAddress.city).isEqualTo("Thessalonike")

        val easyPostRequestFromAddress = easyPostServiceApi.lastCreateOrderRequest?.order?.fromAddress
        assertThat(easyPostRequestFromAddress!!.street1).isEqualTo("Odos Archiepiskopou Makariou G´ 58")
        assertThat(easyPostRequestFromAddress.city).isEqualTo("Lemesos")
    }

    @Test
    fun `getShippingRates sends multiple emails in notification field with cross-border EU shipments`() {
        val originalEmailAddress = "john.doe@gmail.com"

        // Send multiple email for cross-border shipment with destination to UK
        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    UK_ADDRESS,
                    company = "Faire",
                    email = originalEmailAddress,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val lastOrderRequest = easyPostServiceApi.lastCreateOrderRequest
        val options = lastOrderRequest!!.order?.shipments?.single()?.options
        assertThat(options?.notifications).isEqualTo(listOf(FAIRE_EMAIL_NOTIFICATION, RETAILER_EMAIL_NOTIFICATION))
        assertThat(options?.carrier_notification_email).isNull()
    }

    @Test
    fun `getShippingRates sends multiple emails in notification field with cross-border US shipments`() {
        val originalEmailAddress = "john.doe@gmail.com"

        // Send multiple email for cross-border shipment with destination to UK
        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(UK_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    USA_ADDRESS,
                    company = "Faire",
                    email = originalEmailAddress,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val lastOrderRequest = easyPostServiceApi.lastCreateOrderRequest
        val options = lastOrderRequest!!.order?.shipments?.single()?.options
        assertThat(options?.notifications).isEqualTo(listOf(FAIRE_EMAIL_NOTIFICATION, RETAILER_EMAIL_NOTIFICATION))
        assertThat(options?.carrier_notification_email).isNull()
    }

    @Test
    fun `getShippingRates sends multiple emails in notification field with cross-border AU shipments`() {
        val originalEmailAddress = "john.doe@gmail.com"

        // Send multiple email for cross-border shipment with destination to UK
        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(UK_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    AUSTRALIA_ADDRESS,
                    company = "Faire",
                    email = originalEmailAddress,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val lastOrderRequest = easyPostServiceApi.lastCreateOrderRequest
        val options = lastOrderRequest!!.order?.shipments?.single()?.options
        assertThat(options?.notifications).isEqualTo(listOf(FAIRE_EMAIL_NOTIFICATION, RETAILER_EMAIL_NOTIFICATION))
        assertThat(options?.carrier_notification_email).isNull()
    }

    @Test
    fun `getShippingRates sends multiple emails in notification field with cross-border NZ shipments`() {
        val originalEmailAddress = "john.doe@gmail.com"

        // Send multiple email for cross-border shipment with destination to NZ
        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    NEW_ZEALAND_ADDRESS,
                    company = "Faire",
                    email = originalEmailAddress,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val lastOrderRequest = easyPostServiceApi.lastCreateOrderRequest
        val options = lastOrderRequest!!.order?.shipments?.single()?.options
        assertThat(options?.notifications).isEqualTo(listOf(FAIRE_EMAIL_NOTIFICATION, RETAILER_EMAIL_NOTIFICATION))
        assertThat(options?.carrier_notification_email).isNull()
    }

    @Test
    fun `getShippingRates sends retailer email in field carrier notification email with domestic shipments`() {
        val originalEmailAddress = "john.doe@gmail.com"

        // Send multiple email for cross-border shipment with destination to UK
        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(UK_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    UK_ADDRESS,
                    company = "Faire",
                    email = originalEmailAddress,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val lastOrderRequest = easyPostServiceApi.lastCreateOrderRequest
        val options = lastOrderRequest!!.order?.shipments?.single()?.options
        assertThat(options?.notifications).isEmpty()
        assertThat(options?.carrier_notification_email).isEqualTo(RETAILER_OWNER_EMAIL)
    }

    @Test
    fun `getShippingRates provides retailer owner email when the retailer's owner email address is not null`() {
        val originalEmailAddress = "john.doe@gmail.com"

        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    FRANCE_ADDRESS,
                    company = "Faire",
                    email = originalEmailAddress,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val actualEmail = easyPostServiceApi.lastCreateOrderRequest?.order?.toAddress?.email
        assertThat(actualEmail).isEqualTo(RETAILER_OWNER_EMAIL)
    }

    @Test
    fun `getShippingRates sets parcel vendor reference when it is not null`() {
        val testReference = "test-reference-1"

        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(
                parcel.copy(vendorReference = testReference),
            ),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val lastOrderRequest = easyPostServiceApi.lastCreateOrderRequest!!
        val shipment = lastOrderRequest.order!!.shipments.first()
        assertThat(shipment.reference).isEqualTo(testReference)
    }

    @Test
    fun `getEasyPostShipments correctly adds 4x6 labels to the EasyPostShipment option when setting is enabled`() {
        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel, parcel),
            shippingPreferences = ShippingPreferences(labelSize = SHIPPING_LABEL_SIZE_4X6),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            contentDescription = null,
            includeLicenseNumber = false,
            includeFederalTaxId = false,
            containsAlcohol = false,
            endShipperId = null,
            isDhlExpressAvailable = true,
            isUpsGroundSaverAvailable = false,
            isFedExAvailable = false,
            retailerOwnerEmail = null,
            dtfsBillingAccount = null,
        )

        assertThat(easyPostShipments).allMatch { it.options?.label_size == "4x6" }
    }

    @Test
    fun `getEasyPostShipments does not add 4x6 labels to the EasyPostShipment option for non-DHL single parcel orders`() {
        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel),
            shippingPreferences = ShippingPreferences(labelSize = SHIPPING_LABEL_SIZE_4X6),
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

        assertThat(easyPostShipments).allMatch { it.options!!.label_size == null }
    }

    @Test
    fun `getEasyPostShipments adds PDF 4x6 labels for non-DHL orders when label format is PDF`() {
        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel),
            shippingPreferences = ShippingPreferences(
                labelFormat = EasyPostShippingService.LABEL_FORMAT_PDF,
                labelSize = SHIPPING_LABEL_SIZE_4X6,
            ),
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

        assertThat(easyPostShipments).allMatch { it.options?.label_format == EasyPostShippingService.LABEL_FORMAT_PDF }
        assertThat(easyPostShipments).allMatch { it.options?.label_size == "4x6" }
    }

    @Test
    fun `getEasyPostShipments correctly adds 8x11 labels to the EasyPostShipment option`() {
        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel, parcel),
            shippingPreferences = ShippingPreferences(labelSize = SHIPPING_LABEL_SIZE_8X11),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            contentDescription = null,
            includeLicenseNumber = false,
            includeFederalTaxId = false,
            containsAlcohol = false,
            endShipperId = null,
            isDhlExpressAvailable = true,
            isUpsGroundSaverAvailable = false,
            isFedExAvailable = false,
            retailerOwnerEmail = null,
            dtfsBillingAccount = null,
        )

        assertThat(easyPostShipments).allMatch { it.options?.label_size == "8.5x11" }
    }

    @Test
    fun `incoterm should be DDU for international shipments`() {
        val fromAddress = ExpandedAddress(UK_ADDRESS, company = "Faire", email = null, phoneNumber = null)
        val toAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null)

        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = fromAddress,
                toAddress = toAddress,
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.GBP,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val shipment = easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.single()
        assertThat(shipment?.options?.incoterm).isEqualTo(Incoterms.DDU)
    }

    @Test
    fun `incoterm should be DAP for UK domestic shipments`() {
        val fromAddress = ExpandedAddress(UK_ADDRESS, company = "Faire", email = null, phoneNumber = null)
        val toAddress = ExpandedAddress(UK_ADDRESS_NORTH_IRELAND, company = "Faire", email = null, phoneNumber = null)

        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = fromAddress,
                toAddress = toAddress,
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.GBP,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val shipment = easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.single()
        assertThat(shipment?.options?.incoterm).isEqualTo(Incoterms.DAP)
    }

    @Test
    fun `incoterm should be DDU for non-UK domestic shipments`() {
        val fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null)
        val toAddress = ExpandedAddress(USA_ADDRESS_TEXAS, company = "Faire", email = null, phoneNumber = null)

        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = fromAddress,
                toAddress = toAddress,
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.GBP,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val shipment = easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.single()
        assertThat(shipment?.options?.incoterm).isEqualTo(Incoterms.DDU)
    }

    @Test
    fun `should not send freight_charge on EasyPost request`() {
        val originalEmailAddress = "john.doe@gmail.com"

        getShippingRates(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
                toAddress = ExpandedAddress(
                    FRANCE_ADDRESS,
                    company = "Faire",
                    email = originalEmailAddress,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            isReturn = false,
            parcels = listOf(parcel),
            signatureRequired = false,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            brandToken = brandToken,
            shippingLabelPreferences = null,
        )

        val options = easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.single()?.options
        assertThat(options).isNotNull()
        assertThat(options?.freight_charge).isNull()
    }

    @Test
    fun `getEasyPostShipments should add duty_payment when specified`() {
        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel, parcel),
            shippingPreferences = ShippingPreferences(),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            contentDescription = null,
            includeLicenseNumber = false,
            includeFederalTaxId = false,
            containsAlcohol = false,
            endShipperId = null,
            isDhlExpressAvailable = true,
            isUpsGroundSaverAvailable = false,
            isFedExAvailable = false,
            retailerOwnerEmail = null,
            dtfsBillingAccount = DtfBillingAccount.UPS_US,
        )

        assertThat(easyPostShipments).hasSize(2)
        for (easyPostShipment in easyPostShipments) {
            assertThat(easyPostShipment.options?.duty_payment?.type)
                .isEqualTo(EasyPostShipment.Options.DutyPayment.Type.THIRD_PARTY)
            assertThat(easyPostShipment.options?.duty_payment?.account).isEqualTo("C8347A")
            assertThat(easyPostShipment.options?.duty_payment?.country).isEqualTo("US")
            assertThat(easyPostShipment.options?.duty_payment?.postal_code).isEqualTo("94103")
            assertThat(easyPostShipment.options?.duty_payment_account).isNull()
        }
    }

    @Test
    fun `getEasyPostShipments should add duty_payment_account instead of duty_payment for DHL Express`() {
        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel, parcel),
            shippingPreferences = ShippingPreferences(),
            brandCurrency = CurrencyUnit.EUR,
            invoiceNumber = "12345",
            contentDescription = null,
            includeLicenseNumber = false,
            includeFederalTaxId = false,
            containsAlcohol = false,
            endShipperId = null,
            isDhlExpressAvailable = true,
            isUpsGroundSaverAvailable = false,
            isFedExAvailable = false,
            retailerOwnerEmail = null,
            dtfsBillingAccount = DtfBillingAccount.DHL_UK,
        )

        assertThat(easyPostShipments).hasSize(2)
        for (easyPostShipment in easyPostShipments) {
            assertThat(easyPostShipment.options?.duty_payment_account).isEqualTo("231838072")
            assertThat(easyPostShipment.options?.duty_payment).isNull()
        }
    }

    @Test
    fun `suppress_etd is disabled for within the USA`() {
        val easyPostShipments = simplifiedGetEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS_TEXAS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
        )

        assertThat(easyPostShipments.map { it.options?.suppress_etd }).allMatch { it == null }
    }

    @Test
    fun `suppress_etd is disabled for non-USA destinations`() {
        val easyPostShipments = simplifiedGetEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS_TEXAS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
        )

        assertThat(easyPostShipments.map { it.options?.suppress_etd }).allMatch { it == null }
    }

    @Test
    fun `non-intra-EU shipments do not have content description field set`() {
        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(USA_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel),
            shippingPreferences = ShippingPreferences(),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            contentDescription = "Test Product",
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

        assertThat(easyPostShipments.single().options!!.content_description).isNull()
    }

    @Test
    fun `content explanation field has at most CONTENT_DESCRIPTION_CHARACTER_LIMIT character`() {
        val longProductName = "The content explanation should be truncated as it is too many characters in length"
        val expectedTruncation = longProductName.take(CONTENT_DESCRIPTION_CHARACTER_LIMIT)

        val easyPostShipments = easyPostShippingService.getEasyPostShipments(
            fromAddress = ExpandedAddress(FRANCE_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            toAddress = ExpandedAddress(SPAIN_ADDRESS, company = "Faire", email = null, phoneNumber = null),
            customsItemData = listOf(),
            parcels = listOf(parcel),
            shippingPreferences = ShippingPreferences(),
            brandCurrency = CurrencyUnit.EUR,
            invoiceNumber = "12345",
            contentDescription = longProductName,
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

        with(easyPostShipments.single().customs_info!!) {
            assertThat(contents_explanation).isNotNull()
            assertThat(contents_explanation!!.length).isEqualTo(CONTENT_DESCRIPTION_CHARACTER_LIMIT)
            assertThat(contents_explanation).isEqualTo(expectedTruncation)
        }
    }

    private fun simplifiedGetEasyPostShipments(
        fromAddress: ExpandedAddress,
        toAddress: ExpandedAddress,
    ): List<EasyPostShipment> {
        return easyPostShippingService.getEasyPostShipments(
            fromAddress = fromAddress,
            toAddress = toAddress,
            customsItemData = listOf(),
            parcels = listOf(parcel, parcel),
            shippingPreferences = ShippingPreferences(),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = "12345",
            contentDescription = null,
            includeLicenseNumber = false,
            includeFederalTaxId = false,
            containsAlcohol = false,
            endShipperId = null,
            isDhlExpressAvailable = true,
            isUpsGroundSaverAvailable = false,
            isFedExAvailable = false,
            retailerOwnerEmail = null,
            dtfsBillingAccount = null,
        )
    }

    private fun getShippingRates(
        validatedAddresses: ValidatedAddresses,
        customsItemData: List<CustomsItemData>,
        parcels: List<Parcel>,
        brandCurrency: CurrencyUnit,
        invoiceNumber: String?,
        isReturn: Boolean = false,
        signatureRequired: Boolean = false,
        containsAlcohol: Boolean = false,
        brandToken: Token<BRAND>,
        shippingLabelPreferences: ShippingLabelPreferences? = null,
        carriers: List<ShipWithFaireCarrierAccount>? = null,
        dtfsBillingAccount: DtfBillingAccount? = null,
    ): ShippingRateResultData {
        return easyPostShippingService.getShippingRates(
            validatedAddresses = validatedAddresses,
            customsItemData = customsItemData,
            parcels = parcels,
            brandCurrency = brandCurrency,
            invoiceNumber = invoiceNumber,
            isReturn = isReturn,
            shippingPreferences = ShippingPreferences(
                signatureRequired = signatureRequired,
                labelSize = shippingLabelPreferences?.shippingLabelSize,
            ),
            containsAlcohol = containsAlcohol,
            brandToken = brandToken,
            carriers = carriers,
            dtfsBillingAccount = dtfsBillingAccount,
            orderContext = createOrderShippingContext(brandCurrency = brandCurrency),
            userType = PARENT_USER,
        )
    }

    private fun createOrderShippingContext(
        brandCurrency: CurrencyUnit,
    ): OrderShippingContext {
        return OrderShippingContext(
            externalReference = "bo_test_order",
            currency = brandCurrency,
            shipperInformation = ShipmentPurchaserInformation(
                userIdentifier = brandToken.id,
            ),
            receiverInformation = ShipmentReceiverInformation(
                userIdentifier = "r_test_retailer",
                emailAddress = EmailAddress(RETAILER_OWNER_EMAIL),
            ),
            contentDescription = "Test Product",
        )
    }
}
