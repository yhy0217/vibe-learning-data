package com.faire.vendor.easypost.api

import com.faire.common.mapToSet
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostShipment
import com.faire.shipments.ShipmentCarrier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostOrderExtensionsTest {

    private var previousLogLevel: LogLevel = Logger.filterLogLevel

    @BeforeEach
    fun setUpLogCapture() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory(), TestInfoAppender.getFactory())
        Logger.filterLogLevel = LogLevel.WARN
        TestWarningAppender.reset()
        TestInfoAppender.reset()
    }

    @AfterEach
    fun tearDownLogCapture() {
        Logger.filterLogLevel = previousLogLevel
    }

    private val internationalFedExRate = EasyPostRate(
        rate = "10.00",
        list_rate = "20.00",
        uninflated_rate = "10.00",
        service = "INTERNATIONAL",
        carrier = "FedEx",
    )

    private val domesticFedExRate = EasyPostRate(
        rate = "10.00",
        list_rate = "20.00",
        uninflated_rate = "10.00",
        service = "DOMESTIC",
        carrier = "FedEx",
    )

    private val uspsRate = EasyPostRate(
        rate = "10.00",
        uninflated_rate = "10.00",
        service = "DOMESTIC",
        carrier = "USPS",
    )

    private val domesticFedExRateWithoutListRate = EasyPostRate(
        rate = "10.00",
        uninflated_rate = "10.00",
        service = "FEDEX_2_DAY_AM",
        carrier = "FedEx",
    )

    private val upsDapGroundRate = EasyPostRate(
        rate = "49.24",
        list_rate = "87.38",
        retail_rate = "87.38",
        uninflated_rate = "49.24",
        service = "Ground",
        carrier = ShipmentCarrier.UPS_DAP.easyPostName,
    )

    private val dhlRate = EasyPostRate(
        rate = "90.15",
        list_rate = "99.15",
        uninflated_rate = "90.15",
        currency = "DKK",
        carrier = "DHLExpress",
        service = "ExpressWorldwideNonDoc",
    )

    private val domesticAddress = EasyPostAddress(country = "US")
    private val puertoRicoAddress = EasyPostAddress(country = "PR", zip = "00901")
    private val internationalAddress = EasyPostAddress(country = "CA")
    private val canaryIslandsAddress = EasyPostAddress(country = "ES", zip = "35001")
    private val easyPostDhlCanaryIslandsAddress = EasyPostAddress(country = "IC", zip = "35001")
    private val mainlandSpainAddress = EasyPostAddress(country = "ES", zip = "28001")
    private val northernIrelandAddress = EasyPostAddress(country = "GB", zip = "BT1 1AA")
    private val greatBritainAddress = EasyPostAddress(country = "GB", zip = "SW1A 1AA")
    private val customsInfo = EasyPostCustomsInfo()

    @Test
    fun `single parcel order rates are not changed`() {
        val singleParcelOrder = EasyPostOrder(shipments = listOf(EasyPostShipment(selected_rate = internationalFedExRate)))

        assertThat(singleParcelOrder.fixRates()).isEqualTo(
            singleParcelOrder.copy(
                shipments = listOf(
                    singleParcelOrder.shipments.first().copy(
                        selected_rate = internationalFedExRate.copy(original_rate = "10.00", original_list_rate = "20.00"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `multi parcel FedEx order rates are fixed`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(rates = listOf(domesticFedExRate, internationalFedExRate, uspsRate)),
                EasyPostShipment(rates = listOf(uspsRate, domesticFedExRate)),
            ),
        )

        for (shipment in order.fixRates().shipments) {
            assertThat(shipment.rates).contains(uspsRate)
            assertThat(shipment.rates).contains(internationalFedExRate.copy(rate = "5", list_rate = "10", uninflated_rate = "5"))
            assertThat(shipment.rates).contains(domesticFedExRate.copy(rate = "5", list_rate = "10", uninflated_rate = "5"))
        }
    }

    @Test
    fun `multi parcel UPS DAP order rates are fixed`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(rates = listOf(upsDapGroundRate)),
                EasyPostShipment(rates = listOf()),
            ),
        )

        val expectedRate = upsDapGroundRate.copy(
            rate = "24.62",
            list_rate = "43.69",
            retail_rate = "43.69",
            uninflated_rate = "24.62",
        )
        val fixedOrder = order.fixRates()

        assertThat(fixedOrder.shipments).hasSize(2)
        for (shipment in fixedOrder.shipments) {
            assertThat(shipment.rates).containsExactly(expectedRate)
        }
    }

    @Test
    fun `does not log duplicate account when they are the same`() {
        val rateWithAccountId = domesticFedExRate.copy(carrier_account_id = "id")
        val order = EasyPostOrder(
            shipments = listOf(EasyPostShipment(rates = listOf(rateWithAccountId, rateWithAccountId))),
        )

        order.fixRates()

        assertThat(
            TestInfoAppender.removeLastMessageContaining("Found duplicate easypost carrier accounts"),
        ).isNull()
    }

    @Test
    fun `selected rates are NOT updated if carrier is not on the list of carriersWithDuplicatedRate`() {
        val fedexSelectedRateOrder = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = domesticFedExRate),
            ),
        )

        for (shipment in fedexSelectedRateOrder.fixRates().shipments) {
            assertThat(shipment.selected_rate).isEqualTo(
                domesticFedExRate.copy(
                    rate = "10.00",
                    list_rate = "20.00",
                    original_rate = "10.00",
                    original_list_rate = "20.00",
                ),
            )
        }
    }

    @Test
    fun `selected rates are updated if carrier is on the list of carriersWithDuplicatedRate`() {
        val fedexSelectedRateOrder = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = domesticFedExRate),
            ),
        )

        for (shipment in fedexSelectedRateOrder.fixRates(listOf(ShipmentCarrier.FEDEX.easyPostName)).shipments) {
            assertThat(shipment.selected_rate).isEqualTo(
                domesticFedExRate.copy(
                    rate = "5",
                    list_rate = "10",
                    uninflated_rate = "5",
                    original_rate = "10.00",
                    original_list_rate = "20.00",
                ),
            )
        }
    }

    @Test
    fun `missing list_rate is fine`() {
        val fedexSelectedRateOrder = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRateWithoutListRate),
                EasyPostShipment(selected_rate = domesticFedExRateWithoutListRate),
            ),
        )

        for (shipment in fedexSelectedRateOrder.fixRates().shipments) {
            assertThat(shipment.selected_rate).isEqualTo(
                domesticFedExRateWithoutListRate.copy(rate = "10.00", original_rate = "10.00"),
            )
        }
    }

    @Test
    fun `should fix rates for DHL multi-parcel when there are a single and multiple selected rates`() {
        val orderWithSingleRate = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = dhlRate),
                EasyPostShipment(selected_rate = null),
                EasyPostShipment(selected_rate = null),
            ),
        )

        val orderWithMultipleRates = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = dhlRate),
                EasyPostShipment(selected_rate = dhlRate),
                EasyPostShipment(selected_rate = dhlRate),
            ),
        )

        val fixedRatesFromSingleRate = orderWithSingleRate.fixRates(listOf(ShipmentCarrier.DHL_EXPRESS.easyPostName))
            .shipments.map { it.selected_rate }
        val fixedRatesFromMultipleRates = orderWithMultipleRates.fixRates(listOf(ShipmentCarrier.DHL_EXPRESS.easyPostName))
            .shipments.map { it.selected_rate }

        for ((fixedRateFromSingleRate, fixedRateFromMultipleRate) in fixedRatesFromSingleRate.zip(fixedRatesFromMultipleRates)) {
            assertThat(fixedRateFromSingleRate?.rate)
                .isEqualTo(fixedRateFromMultipleRate?.rate)
                .isEqualTo("30.05")
            assertThat(fixedRateFromSingleRate?.list_rate)
                .isEqualTo(fixedRateFromMultipleRate?.list_rate)
                .isEqualTo("33.05")
            assertThat(fixedRateFromSingleRate?.uninflated_rate)
                .isEqualTo(fixedRateFromMultipleRate?.uninflated_rate)
                .isEqualTo("30.05")
            assertThat(fixedRateFromSingleRate?.currency)
                .isEqualTo(fixedRateFromMultipleRate?.currency)
                .isEqualTo("DKK")
            assertThat(fixedRateFromSingleRate?.carrier)
                .isEqualTo(fixedRateFromMultipleRate?.carrier)
                .isEqualTo("DHLExpress")
            assertThat(fixedRateFromSingleRate?.service)
                .isEqualTo(fixedRateFromMultipleRate?.service)
                .isEqualTo("ExpressWorldwideNonDoc")
        }
    }

    @Test
    fun `validation does not warn when UPS multi-parcel selected rates are equal`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = upsDapGroundRate),
                EasyPostShipment(selected_rate = upsDapGroundRate),
            ),
        )

        order.fixRates(listOf(ShipmentCarrier.UPS_DAP.easyPostName))

        assertNoValidationWarning()
    }

    @Test
    fun `validation does not warn when FedEx multi-parcel has rate only on first shipment`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = null),
            ),
        )

        order.fixRates()

        assertNoValidationWarning()
    }

    @Test
    fun `validation does not warn when FedEx non-first shipments return penny rate quirk`() {
        val pennyFedExRate = domesticFedExRate.copy(rate = "0.01", list_rate = "0.01")
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = pennyFedExRate),
                EasyPostShipment(selected_rate = pennyFedExRate),
            ),
        )

        order.fixRates()

        assertNoValidationWarning()
    }

    @Test
    fun `validation does not warn when domestic first shipment is missing customs info`() {
        val order = EasyPostOrder(
            fromAddress = domesticAddress,
            toAddress = domesticAddress,
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = null),
            ),
        )

        order.fixRates()

        assertNoValidationWarning()
    }

    @Test
    fun `validation does not warn when UPS multi-parcel US to Puerto Rico shipment is missing customs info`() {
        val order = EasyPostOrder(
            fromAddress = domesticAddress,
            toAddress = puertoRicoAddress,
            shipments = listOf(
                EasyPostShipment(selected_rate = upsDapGroundRate),
                EasyPostShipment(selected_rate = null),
            ),
        )

        order.fixRates()

        assertNoValidationWarning()
    }

    @Test
    fun `validation does not warn when UPS multi-parcel Puerto Rico to US shipment is missing customs info`() {
        val order = EasyPostOrder(
            fromAddress = puertoRicoAddress,
            toAddress = domesticAddress,
            shipments = listOf(
                EasyPostShipment(selected_rate = upsDapGroundRate),
                EasyPostShipment(selected_rate = null),
            ),
        )

        order.fixRates()

        assertNoValidationWarning()
    }

    @Test
    fun `validation warns FIRST_SHIPMENT_MISSING_CUSTOMS_INFO when international first shipment is missing customs info`() {
        val order = EasyPostOrder(
            fromAddress = domesticAddress,
            toAddress = internationalAddress,
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = null, customs_info = customsInfo),
            ),
        )

        order.fixRates()

        assertValidationWarningWithReasons("FIRST_SHIPMENT_MISSING_CUSTOMS_INFO")
    }

    @Test
    fun `validation warns FIRST_SHIPMENT_MISSING_CUSTOMS_INFO when Canary Islands shipment is missing customs info`() {
        val order = EasyPostOrder(
            fromAddress = canaryIslandsAddress,
            toAddress = mainlandSpainAddress,
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = null, customs_info = customsInfo),
            ),
        )

        order.fixRates()

        assertValidationWarningWithReasons("FIRST_SHIPMENT_MISSING_CUSTOMS_INFO")
    }

    @Test
    fun `validation warns FIRST_SHIPMENT_MISSING_CUSTOMS_INFO when EasyPost DHL Canary Islands shipment is missing customs info`() {
        val order = EasyPostOrder(
            fromAddress = easyPostDhlCanaryIslandsAddress,
            toAddress = mainlandSpainAddress,
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = null, customs_info = customsInfo),
            ),
        )

        order.fixRates()

        assertValidationWarningWithReasons("FIRST_SHIPMENT_MISSING_CUSTOMS_INFO")
    }

    @Test
    fun `validation warns FIRST_SHIPMENT_MISSING_CUSTOMS_INFO when Northern Ireland shipment is missing customs info`() {
        val order = EasyPostOrder(
            fromAddress = northernIrelandAddress,
            toAddress = greatBritainAddress,
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = null, customs_info = customsInfo),
            ),
        )

        order.fixRates()

        assertValidationWarningWithReasons("FIRST_SHIPMENT_MISSING_CUSTOMS_INFO")
    }

    @Test
    fun `validation is skipped for single-shipment orders even with mismatched data`() {
        val order = EasyPostOrder(shipments = listOf(EasyPostShipment(selected_rate = domesticFedExRate)))

        order.fixRates()

        assertNoValidationWarning()
    }

    @Test
    fun `validation does not warn for carriers outside both lists`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = uspsRate),
                EasyPostShipment(selected_rate = null),
            ),
        )

        order.fixRates()

        assertNoValidationWarning()
    }

    @Test
    fun `validation warns DUPLICATED_RATES_NOT_EQUAL when UPS rates differ across shipments`() {
        val cheaperUpsRate = upsDapGroundRate.copy(rate = "30.00")
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = upsDapGroundRate),
                EasyPostShipment(selected_rate = cheaperUpsRate),
            ),
        )

        order.fixRates(listOf(ShipmentCarrier.UPS_DAP.easyPostName))

        assertValidationWarningWithReasons("DUPLICATED_RATES_NOT_EQUAL")
    }

    @Test
    fun `validation warns DUPLICATED_RATE_MISSING_ON_SHIPMENT when UPS rate is null on a shipment`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = upsDapGroundRate),
                EasyPostShipment(selected_rate = null),
            ),
        )

        order.fixRates(listOf(ShipmentCarrier.UPS_DAP.easyPostName))

        assertValidationWarningWithReasons("DUPLICATED_RATE_MISSING_ON_SHIPMENT")
    }

    @Test
    fun `validation warns FIRST_SHIPMENT_MISSING_SELECTED_RATE when FedEx rate appears only on shipment two`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = null),
                EasyPostShipment(selected_rate = domesticFedExRate),
            ),
        )

        order.fixRates()

        assertValidationWarningWithReasons(
            "FIRST_SHIPMENT_MISSING_SELECTED_RATE",
            "NON_FIRST_SHIPMENT_HAS_SELECTED_RATE",
        )
    }

    @Test
    fun `validation warns NON_FIRST_SHIPMENT_HAS_SELECTED_RATE when FedEx returns full rate on shipment two`() {
        val order = EasyPostOrder(
            shipments = listOf(
                EasyPostShipment(selected_rate = domesticFedExRate),
                EasyPostShipment(selected_rate = domesticFedExRate),
            ),
        )

        order.fixRates()

        assertValidationWarningWithReasons("NON_FIRST_SHIPMENT_HAS_SELECTED_RATE")
    }

    private fun assertNoValidationWarning() {
        assertThat(
            TestWarningAppender.removeLastMessageContaining("EasyPost multi-parcel validation failed"),
        ).isNull()
    }

    private fun assertValidationWarningWithReasons(vararg expectedReasons: String) {
        val entry = checkNotNull(
            TestWarningAppender.takeLastEntryContaining { logData ->
                logData.message.contains("EasyPost multi-parcel validation failed")
            },
        )
        val reasonTag = entry.metadata["reason"]
        assertThat(reasonTag).isInstanceOf(List::class.java)
        val actualReasons = (reasonTag as List<*>).mapToSet { it.toString() }
        assertThat(actualReasons).containsExactlyInAnyOrder(*expectedReasons)
        val carrierTag = entry.metadata["carrier"]
        assertThat(carrierTag).isInstanceOf(List::class.java)
        assertThat((carrierTag as List<*>)).isNotEmpty()
    }
}
