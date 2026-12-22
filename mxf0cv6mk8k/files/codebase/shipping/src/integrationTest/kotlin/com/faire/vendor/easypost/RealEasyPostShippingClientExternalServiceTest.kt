package com.faire.vendor.easypost

import com.faire.address.Country
import com.faire.core.http.OkHttpClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCarrierAccount
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostCustomsItem
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostShipment.Options.Incoterms
import com.faire.proto.easypost.EasyPostUserType
import com.faire.settings.EasyPostSetting
import com.faire.settings.SettingsMutator
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.modules.EasyPostModule
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

private const val FAIRE_WAREHOUSE_PHONE_NUMBER = "602-682-1731"

private val usaCarrierAccounts = listOf(
    EasyPostCarrierAccount(id = "ca_ccaa15255ed84551a67a790f6e6b7e27"), // US FedEx account
    EasyPostCarrierAccount(id = "ca_c23efa0f72164bc98dd36da71598e114"), // US UPS account
    EasyPostCarrierAccount(id = "ca_0241714440764054be8386767a06d01d"), // US USPS account
)

private val gbrCarrierAccounts = listOf(
    EasyPostCarrierAccount(id = "ca_9a00b66917f94113818ee095664d8775"), // FedEx UK Account
)

// Mirrors FaireAddresses.currentWarehouseAddress in backend-shipments-api (production warehouse phone number).
private val faireWarehouseAddress = EasyPostAddress(
    company = "c/o Updike Distribution Logistics",
    street1 = "2850 South 900 West",
    street2 = "Suite D",
    city = "Salt Lake City",
    state = "UT",
    zip = "84119",
    country = "US",
    phone = FAIRE_WAREHOUSE_PHONE_NUMBER,
)

private val soles4SoulsDonationAddress = EasyPostAddress(
    name = "DeAnn Caldwell",
    company = "Attn: Faire",
    street1 = "1169 County Road 868",
    city = "Wadley",
    state = "AL",
    zip = "36276",
    country = "US",
    phone = "256-395-0268",
)

private val cancerResearchUkDonationAddress = EasyPostAddress(
    name = "FAO Fran Coveney",
    company = "Cancer Research UK",
    street1 = "36 Cranbrook Road",
    street2 = "South 20 Hub, Ilford Hub",
    city = "Ilford",
    zip = "IG1 4NF",
    country = "GB",
    phone = "+44 1708 384103",
)

private val birminghamAddress = EasyPostAddress(
    name = "Faire Employee",
    company = "Faire",
    street1 = "1 Centenary Square",
    city = "Birmingham",
    zip = "B1 1HQ",
    country = "GB",
    phone = "+447305691173",
)

/**
 * This is an integration test that uses the real EasyPost API through
 * [com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient]: it overrides
 * the fake EasyPost module back to [EasyPostModule] and swaps the fake OkHttp client for [OkHttpClientModule], so
 * requests leave the process.
 *
 * In order to run it, set the default EasyPost API key (ShippingSecretConfigKey.EASY_POST_API_KEY_FAIRE_ENTITY, or its
 * BackendConfigKey.EASY_POST_API_KEY_FAIRE_ENTITY fallback) and the carrier accounts below.
 * The API key and carrier account ids can be found in our EasyPost account (credentials in 1Password).
 *
 * This test is intended to represent a set of test cases that should be covered if any
 * EasyPost configurations change.
 *
 * USING THE PROD API KEY MAKES REAL REQUESTS - USE WITH CAUTION
 * (although you might not get FedEx rates back using a Test API Key...)
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@Disabled("Interacts with external EasyPost service")
internal class RealEasyPostShippingClientExternalServiceTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(EasyPostModule)
            }
        },
    ) {}

    @Inject
    private lateinit var easyPostClient: EasyPostShippingClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shipmentsVendorLogKinesisRecorder: ShipmentsVendorLogKinesisRecorder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @BeforeEach
    fun setUp() {
        settingsMutator.writeConfiguration(EasyPostSetting.EASYPOST_CARRIER_ACCOUNTS_V2) {
            segments {
                country(Country.GBR) { directValue = gbrCarrierAccounts }
                default { directValue = usaCarrierAccounts }
            }
        }
    }

    // As of January 2020, our return orders are treated as non-returns in EasyPost
    //  to support FedEx ground rates on orders with multiple shipments
    @Test
    fun `US order with single shipment has FEDEX_GROUND rates`() {
        val request = EasyPostCreateOrderRequest(
            order = buildDomesticUsaOrder(),
            userType = EasyPostUserType.PARENT_USER,
        )
        val order = easyPostClient.createOrder(request)

        assertThat(order.shipments).hasSize(1)
        assertAllShipmentsHaveCarrierAndService(order, ShipmentCarrier.FEDEX, "FEDEX_GROUND")

        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.last()) { // Last element is the "create order" request
            assertThat(responseCode).isEqualTo(201)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("order")
            assertThat(responseJson).contains("rates")
        }
    }

    @Test
    fun `EasyPost create order request should contain a non null reference token`() {
        val response = easyPostClient.createOrder(
            EasyPostCreateOrderRequest(
                reference = "bo_external_service_test",
                userType = EasyPostUserType.PARENT_USER,
                order = EasyPostOrder(
                    fromAddress = soles4SoulsDonationAddress,
                    toAddress = faireWarehouseAddress,
                    shipments = listOf(
                        EasyPostShipment(parcel = EasyPostParcel(width = 1F, height = 1F, length = 1F, weight = 2F)),
                    ),
                ),
            ),
        )

        assertThat(response.reference).isNotNull()
    }

    // As of January 2020, our return orders are treated as non-returns in EasyPost
    //  to support FedEx ground rates on orders with multiple shipments
    @Test
    fun `US order with multiple shipments has FEDEX_GROUND rates`() {
        val request = EasyPostCreateOrderRequest(
            order = buildDomesticUsaOrder(shipments = 5),
            userType = EasyPostUserType.PARENT_USER,
        )
        val order = easyPostClient.createOrder(request)

        assertThat(order.shipments).hasSize(5)
        assertAllShipmentsHaveCarrierAndService(order, ShipmentCarrier.FEDEX, "FEDEX_GROUND")
    }

    @Test
    fun `US return order with single shipment has UPS ground rates`() {
        val request = EasyPostCreateOrderRequest(
            order = buildDomesticUsaOrder().copy(isReturn = true),
            userType = EasyPostUserType.PARENT_USER,
        )
        val order = easyPostClient.createOrder(request)

        assertThat(order.shipments).hasSize(1)
        assertAllShipmentsHaveCarrierAndService(order, ShipmentCarrier.UPS, "Ground")
    }

    @Test
    fun `US return order with multiple shipments has UPS ground rates`() {
        val request = EasyPostCreateOrderRequest(
            order = buildDomesticUsaOrder(shipments = 5).copy(isReturn = true),
            userType = EasyPostUserType.PARENT_USER,
        )
        val order = easyPostClient.createOrder(request)

        assertThat(order.shipments).hasSize(5)
        assertAllShipmentsHaveCarrierAndService(order, ShipmentCarrier.UPS, "Ground")
    }

    @Test
    fun `GBR return order with single shipment has FEDEX_DISTANCE_DEFERRED rates`() {
        val request = EasyPostCreateOrderRequest(
            order = buildDomesticGbrOrder(),
            userType = EasyPostUserType.PARENT_USER,
        )
        val order = easyPostClient.createOrder(request)

        assertThat(order.shipments).hasSize(1)
        assertAllShipmentsHaveCarrierAndService(order, ShipmentCarrier.FEDEX, "FEDEX_DISTANCE_DEFERRED")
    }

    @Test
    fun `GBR return order with multiple shipments has FEDEX_DISTANCE_DEFERRED rates`() {
        val request = EasyPostCreateOrderRequest(
            order = buildDomesticGbrOrder(shipments = 5),
            userType = EasyPostUserType.PARENT_USER,
        )
        val order = easyPostClient.createOrder(request)

        assertThat(order.shipments).hasSize(5)
        assertAllShipmentsHaveCarrierAndService(order, ShipmentCarrier.FEDEX, "FEDEX_DISTANCE_DEFERRED")
    }

    @Test
    fun `Shipment from USA to GBR has INTERNATIONAL_ECONOMY rates`() {
        val request = EasyPostCreateOrderRequest(
            order = buildUsaToGbrOrder(),
            userType = EasyPostUserType.PARENT_USER,
        )
        val order = easyPostClient.createOrder(request)

        assertThat(order.shipments).hasSize(1)
        assertAllShipmentsHaveCarrierAndService(order, ShipmentCarrier.FEDEX, "INTERNATIONAL_ECONOMY")
    }

    @Test
    fun `international invoice DAP vs DDP`() {
        val customsInfo = EasyPostCustomsInfo(
            eel_pfc = "NOEEI 30.37(a)",
            contents_type = "merchandise",
            restriction_type = "none",
            customs_items = listOf(
                EasyPostCustomsItem(
                    description = "Pearl Gemstone Birthday Card",
                    quantity = 60.0f,
                    value_ = 150.0f,
                    hs_tariff_number = "123342",
                    code = "oi_9bw98t5739",
                    origin_country = "US",
                ),
            ),
        )

        fun buyShipment(incoterms: Incoterms) {
            val order = buildUsaToGbrOrder()
            val request = EasyPostCreateOrderRequest(
                userType = EasyPostUserType.PARENT_USER,
                order = order.copy(
                    shipments = order.shipments.map {
                        it.copy(customs_info = customsInfo, options = EasyPostShipment.Options(incoterm = incoterms))
                    },
                ),
            )

            val createdOrder = easyPostClient.createOrder(request)
            val boughtOrder = easyPostClient.buyOrder(createdOrder, "INTERNATIONAL_ECONOMY", ShipmentCarrier.FEDEX)
            println("$incoterms: " + boughtOrder.shipments.single().forms.map { it.form_url })
        }

        // DAP: https://easypost-files.s3-us-west-2.amazonaws.com/files/form/20210629/e271a8d5467f445ebe8ceb662df09759.pdf
        buyShipment(Incoterms.DAP)

        // DDP: https://easypost-files.s3-us-west-2.amazonaws.com/files/form/20210629/adbfc6e8382d47c7ab9bac110176adb3.pdf
        buyShipment(Incoterms.DDP)
    }

    private fun assertAllShipmentsHaveCarrierAndService(
        order: EasyPostOrder,
        carrier: ShipmentCarrier,
        service: String,
    ) {
        order.shipments.forEach { shipment ->
            assertThat(shipment.rates).anyMatch { it.carrier == carrier.easyPostName && it.service == service }
        }
    }

    private fun buildDomesticUsaOrder(shipments: Int = 1): EasyPostOrder {
        return buildOrder(toAddress = faireWarehouseAddress, fromAddress = soles4SoulsDonationAddress, shipments = shipments)
    }

    private fun buildUsaToGbrOrder(shipments: Int = 1): EasyPostOrder {
        return buildOrder(toAddress = cancerResearchUkDonationAddress, fromAddress = faireWarehouseAddress, shipments = shipments)
    }

    private fun buildDomesticGbrOrder(shipments: Int = 1): EasyPostOrder {
        return buildOrder(toAddress = cancerResearchUkDonationAddress, fromAddress = birminghamAddress, shipments = shipments)
    }

    private fun buildOrder(toAddress: EasyPostAddress, fromAddress: EasyPostAddress, shipments: Int): EasyPostOrder {
        val shipment = EasyPostShipment(
            parcel = EasyPostParcel(height = 12.0f, width = 12.0f, length = 12.0f, weight = 16.0f),
        )

        return EasyPostOrder(
            fromAddress = fromAddress,
            toAddress = toAddress,
            shipments = List(shipments) { shipment },
            isReturn = false,
        )
    }

    private fun getShipmentVendorLogRecords(): List<ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord> {
        shipmentsVendorLogKinesisRecorder.flush()
        return kinesisFirehoseClient.getRecords(
            stream = KinesisFirehoseClient.SHIPMENTS_VENDOR_LOG,
        ) as List<ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord>
    }
}
