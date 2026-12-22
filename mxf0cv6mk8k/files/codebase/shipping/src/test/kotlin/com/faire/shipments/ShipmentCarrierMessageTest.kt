package com.faire.shipments

import com.faire.address.AddressFixtures.CANADA_ADDRESS_NB
import com.faire.address.AddressFixtures.CANADA_ADDRESS_ONTARIO
import com.faire.api.isServiceException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.Address
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.brand_orders.ShipmentServiceException
import com.faire.shipments.carriers.CarrierMessageType
import com.faire.shipments.carriers.RealCarrierMessageService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentCarrierMessageTest {
    private val stringTranslator = NoopStringTranslator()
    private val shipWithFaireService: ShipWithFaireService = mockk()
    private lateinit var carrierMessageService: RealCarrierMessageService

    @BeforeEach
    fun setUp() {
        carrierMessageService = RealCarrierMessageService(
            shipWithFaireService = shipWithFaireService,
            stringTranslator = stringTranslator,
        )
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } answers {
            listOf(
                ShipWithFaireCarrierAccount(carrier = ShipmentCarrier.FEDEX.easyPostName),
                ShipWithFaireCarrierAccount(carrier = ShipmentCarrier.DHL_ECOMMERCE.easyPostName),
                ShipWithFaireCarrierAccount(carrier = ShipmentCarrier.DHL_EXPRESS.easyPostName),
                ShipWithFaireCarrierAccount(carrier = ShipmentCarrier.UPS.easyPostName),
                ShipWithFaireCarrierAccount(carrier = ShipmentCarrier.CANADA_POST.easyPostName),
                ShipWithFaireCarrierAccount(carrier = ShipmentCarrier.USPS.easyPostName),
            )
        }
    }

    @Test
    fun `exact messages map correctly`() {
        val brandToken = Token.generate<BRAND>()

        val invalidPhoneMessage = CarrierMessage(
            carrierName = ShipmentCarrier.FEDEX.easyPostName,
            message = "Invalid sender phone number",
        )

        val productsNotAvailableMessage = CarrierMessage(
            carrierName = ShipmentCarrier.DHL_ECOMMERCE.easyPostName,
            message = "Products not available between this origin and destination (network segment)",
        )

        val customsMissingMessage = CarrierMessage(
            carrierName = ShipmentCarrier.UPS.easyPostName,
            message = "Customs info required for DHLExpress international rates.",
        )

        val carrierMessageList = listOf(invalidPhoneMessage, productsNotAvailableMessage, customsMissingMessage)

        val carriersWithRates = setOf(
            ShipmentCarrier.CANADA_POST.easyPostName,
            ShipmentCarrier.USPS.easyPostName,
        )

        val fromAddress = ExpandedAddress(
            address = CANADA_ADDRESS_ONTARIO,
            company = "Faire",
            email = null,
            phoneNumber = null,
        )

        val toAddress = ExpandedAddress(
            address = CANADA_ADDRESS_NB,
            company = "Faire",
            email = null,
            phoneNumber = null,
        )

        val translatedMessages = carrierMessageService.handleCarrierMessages(
            carrierMessages = carrierMessageList,
            carriersWithRates = carriersWithRates,
            fromAddress = fromAddress,
            toAddress = toAddress,
            brandToken = brandToken,
        )

        assertThat(translatedMessages[0].message).isEqualTo(
            CarrierMessageType.FEDEX_INVALID_SENDER_PHONE_NUMBER.toStringMessage(stringTranslator),
        )
        assertThat(translatedMessages[1].message).isEqualTo(
            CarrierMessageType.PRODUCTS_NOT_AVAILABLE.toStringMessage(stringTranslator),
        )
        assertThat(translatedMessages[2].message).isEqualTo(
            CarrierMessageType.CUSTOMS.toStringMessage(stringTranslator),
        )
    }

    @Test
    fun `carrier messages are returned with user friendly messages`() {
        val carrierMessages = listOf(
            CarrierMessage(
                carrierName = ShipmentCarrier.UPS.easyPostName,
                message = "Package exceeds the maximum length constraint of 108 inches. Length is the longest side of a package.",
            ),
        )

        val translatedMessages = handleCarrierMessages(
            carrierMessages = carrierMessages,
            carriersWithRates = allCarrierNames() - ShipmentCarrier.UPS.easyPostName,
        )

        with(translatedMessages.single()) {
            assertThat(carrierName).isEqualTo("ups")
            assertThat(message).isEqualTo(CarrierMessageType.UPS_MAX_LENGTH.toStringMessage(stringTranslator))
        }
    }

    @Test
    fun `UPS package dimensions exceed maximum size limits message maps to max size`() {
        assertUpsMessageMapsToMaxSize(
            "Package dimensions exceed maximum size limits. Length (48.0\") + Girth (180.0\") = " +
                "228.0\" exceeds the maximum of 165\" allowed by UPS.",
        )
    }

    @Test
    fun `UPS returned package exceeds the maximum size total constraints message maps to max size`() {
        assertUpsMessageMapsToMaxSize(
            "UPS returned the error message: Package exceeds the maximum size total constraints.",
        )
    }

    @Test
    fun `UPS unable to retrieve rates for destination address maps to invalid destination address`() {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.UPS,
            message = "Unable to retrieve rates for destination address. Please verify shipment parameters.",
            expectedType = CarrierMessageType.INVALID_DESTINATION_ADDRESS,
        )
    }

    @Test
    fun `UPS carrier failed to respond maps to carrier not responding`() {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.UPS_SUREPOST,
            message = "The carrier failed to respond, please try again.",
            expectedType = CarrierMessageType.CARRIER_NOT_RESPONDING,
        )
    }

    @Test
    fun `FedEx unprocessable response maps to carrier not responding`() {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.FEDEX,
            message = "The carrier returned a response we were not able to process. Please try again later.",
            expectedType = CarrierMessageType.CARRIER_NOT_RESPONDING,
        )
    }

    @Test
    fun `FedEx connection timed out maps to carrier not responding`() {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.FEDEX,
            message = "Connection to the carrier timed out. Please try again later.",
            expectedType = CarrierMessageType.CARRIER_NOT_RESPONDING,
        )
    }

    @Test
    fun `UPS no rate response received maps to carrier not responding`() {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.UPS,
            message = "No rate response received.",
            expectedType = CarrierMessageType.CARRIER_NOT_RESPONDING,
        )
    }

    @Test
    fun `carrier did not respond within timeout maps to carrier not responding`() {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.DHL_EXPRESS,
            message = "Carrier did not respond within 30 seconds.",
            expectedType = CarrierMessageType.CARRIER_NOT_RESPONDING,
        )
    }

    @Test
    fun `UPS origin or destination address issue maps to invalid address`() {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.UPS,
            message = "UPS has indicated there is an issue with your origin or destination address. " +
                "Please verify the addresses and try again.",
            expectedType = CarrierMessageType.INVALID_ADDRESS,
        )
    }

    @Test
    fun `carrier messages are not shown if rates exist`() {
        val carrierMessages = listOf(
            CarrierMessage(
                carrierName = ShipmentCarrier.UPS.easyPostName,
                message = "Package exceeds the maximum length constraint of 274 cm. Length is the longest side of a package.",
            ),
        )

        val translatedMessages = handleCarrierMessages(
            carrierMessages = carrierMessages,
            carriersWithRates = allCarrierNames(),
        )

        assertThat(translatedMessages).isEmpty()
    }

    @Test
    fun `default message is returned when a carrier has no rate or message`() {
        val translatedMessages = handleCarrierMessages(
            carrierMessages = listOf(),
            carriersWithRates = allCarrierNames() - ShipmentCarrier.UPS.easyPostName,
        )

        with(translatedMessages.single()) {
            assertThat(carrierName).isEqualTo("ups")
            assertThat(message).isEqualTo(CarrierMessageType.SWF_ERROR_FALLBACK.toStringMessage(stringTranslator))
        }
    }

    @Test
    fun `multiple error messages are returned from the same carrier`() {
        val carrierMessages = listOf(
            CarrierMessage(
                carrierName = ShipmentCarrier.UPS.easyPostName,
                message = "Package exceeds the maximum length constraint of 274 cm. Length is the longest side of a package.",
            ),
            CarrierMessage(
                carrierName = ShipmentCarrier.UPS.easyPostName,
                message = "Unable to retrieve rates for a PO Box destination address.",
            ),
        )

        val translatedMessages = handleCarrierMessages(
            carrierMessages = carrierMessages,
            carriersWithRates = allCarrierNames() - ShipmentCarrier.UPS.easyPostName,
        )

        assertThat(translatedMessages).hasSize(2)
        assertThat(translatedMessages).allSatisfy {
            assertThat(it.carrierName).isEqualTo("ups")
        }
    }

    @Test
    fun `postal mismatch errors throws loudly`() {
        val brandToken = Token.generate<BRAND>()

        val invalidPostalCodeMessage = CarrierMessage(
            carrierName = ShipmentCarrier.FEDEX.easyPostName,
            message = "The postal code 60446 is invalid for NY United States.",
        )

        val fromAddress = ExpandedAddress(CANADA_ADDRESS_ONTARIO, "Faire", null, null)

        val toAddress = ExpandedAddress(CANADA_ADDRESS_NB, "Faire", null, null)

        assertThatThrownBy {
            carrierMessageService.handleCarrierMessages(
                carrierMessages = listOf(invalidPostalCodeMessage),
                carriersWithRates = setOf("Canpar", "RoyalMail"),
                fromAddress = fromAddress,
                toAddress = toAddress,
                brandToken = brandToken,
            )
        }.isServiceException(type = ShipmentServiceException.Type.GENERAL_STATE_POSTAL_CODE_MISMATCH)
    }

    @Test
    fun `postal mismatch errors throw origin postal code mismatch`() {
        val brandToken = Token.generate<BRAND>()

        val invalidPostalCodeMessage = CarrierMessage(
            carrierName = ShipmentCarrier.UPS.easyPostName,
            message = "The postal code 90210 is invalid for NY United States",
        )

        val fromAddress = ExpandedAddress(
            address = Address(
                address1 = "890 Fifth Avenue",
                postalCode = "90210",
                city = "New York",
                state = "NY",
                country = "USA",
            ),
            company = "Faire",
            email = null,
            phoneNumber = null,
        )

        val toAddress = ExpandedAddress(CANADA_ADDRESS_NB, "Faire", null, null)

        assertThatThrownBy {
            carrierMessageService.handleCarrierMessages(
                carrierMessages = listOf(invalidPostalCodeMessage),
                carriersWithRates = setOf("Canpar", "RoyalMail"),
                fromAddress = fromAddress,
                toAddress = toAddress,
                brandToken = brandToken,
            )
        }.isServiceException(type = ShipmentServiceException.Type.ORIGIN_STATE_POSTAL_CODE_MISMATCH)
    }

    @Test
    fun `messages not within carrierMessageMap map correctly`() {
        val brandToken = Token.generate<BRAND>()

        val underweightMessage = CarrierMessage(
            carrierName = ShipmentCarrier.DHL_EXPRESS.easyPostName,
            message = "0.000 is less than minimum value 0.001",
        )

        val carriersWithRates = setOf("Canpar", "RoyalMail")

        val fromAddress = ExpandedAddress(
            address = CANADA_ADDRESS_ONTARIO,
            company = "Faire",
            email = null,
            phoneNumber = null,
        )

        val toAddress = ExpandedAddress(
            address = CANADA_ADDRESS_NB,
            company = "Faire",
            email = null,
            phoneNumber = null,
        )

        val translatedMessages = carrierMessageService.handleCarrierMessages(
            carrierMessages = listOf(underweightMessage),
            carriersWithRates = carriersWithRates,
            fromAddress = fromAddress,
            toAddress = toAddress,
            brandToken = brandToken,
        )

        assertThat(translatedMessages[0].message).isEqualTo(
            CarrierMessageType.UPS_MIN_WEIGHT.toStringMessage(stringTranslator),
        )
    }

    @Test
    fun `unknown messages map correctly and fire a metric`() {
        val brandToken = Token.generate<BRAND>()

        val unknownMessage1 = CarrierMessage(
            carrierName = ShipmentCarrier.CANADA_POST.easyPostName,
            message = "An unknown message",
        )

        val unknownMessage2 = CarrierMessage(
            carrierName = ShipmentCarrier.UPS.easyPostName,
            message = "unknown message 2",
        )

        val carrierMessageList = listOf(unknownMessage1, unknownMessage1, unknownMessage2)

        val carriersWithRates = setOf(
            ShipmentCarrier.DHL_EXPRESS.easyPostName,
            ShipmentCarrier.FEDEX.easyPostName,
        )

        val fromAddress = ExpandedAddress(
            address = CANADA_ADDRESS_ONTARIO,
            company = "Faire",
            email = null,
            phoneNumber = null,
        )

        val toAddress = ExpandedAddress(
            address = CANADA_ADDRESS_NB,
            company = "Faire",
            email = null,
            phoneNumber = null,
        )

        val translatedMessagesList = carrierMessageService.handleCarrierMessages(
            carrierMessages = carrierMessageList,
            carriersWithRates = carriersWithRates,
            fromAddress = fromAddress,
            toAddress = toAddress,
            brandToken = brandToken,
        )

        for (translatedMessage in translatedMessagesList) {
            assertThat(translatedMessage.message).isEqualTo(
                CarrierMessageType.SWF_ERROR_FALLBACK.toStringMessage(stringTranslator),
            )
        }
    }

    private fun handleCarrierMessages(
        carrierMessages: List<CarrierMessage>,
        carriersWithRates: Set<String>,
    ): List<CarrierMessage> {
        return carrierMessageService.handleCarrierMessages(
            carrierMessages = carrierMessages,
            carriersWithRates = carriersWithRates,
            fromAddress = ExpandedAddress(
                address = CANADA_ADDRESS_ONTARIO,
                company = "Faire",
                email = null,
                phoneNumber = null,
            ),
            toAddress = ExpandedAddress(
                address = CANADA_ADDRESS_NB,
                company = "Faire",
                email = null,
                phoneNumber = null,
            ),
            brandToken = Token.generate<BRAND>(),
        )
    }

    private fun assertUpsMessageMapsToMaxSize(message: String) {
        assertMessageMapsToType(
            carrier = ShipmentCarrier.UPS,
            message = message,
            expectedType = CarrierMessageType.MAX_SIZE,
        )
    }

    private fun assertMessageMapsToType(
        carrier: ShipmentCarrier,
        message: String,
        expectedType: CarrierMessageType,
    ) {
        val translatedMessages = handleCarrierMessages(
            carrierMessages = listOf(
                CarrierMessage(
                    carrierName = carrier.easyPostName,
                    message = message,
                ),
            ),
            carriersWithRates = allCarrierNames() - carrier.easyPostName,
        )

        with(translatedMessages.single()) {
            assertThat(carrierName).isEqualTo(carrier.easyPostName.lowercase())
            assertThat(type).isEqualTo(expectedType.name)
            assertThat(this.message).isEqualTo(expectedType.toStringMessage(stringTranslator))
        }
    }

    private fun allCarrierNames(): Set<String> {
        return setOf(
            ShipmentCarrier.FEDEX.easyPostName,
            ShipmentCarrier.DHL_ECOMMERCE.easyPostName,
            ShipmentCarrier.DHL_EXPRESS.easyPostName,
            ShipmentCarrier.UPS.easyPostName,
            ShipmentCarrier.CANADA_POST.easyPostName,
            ShipmentCarrier.USPS.easyPostName,
        )
    }
}
