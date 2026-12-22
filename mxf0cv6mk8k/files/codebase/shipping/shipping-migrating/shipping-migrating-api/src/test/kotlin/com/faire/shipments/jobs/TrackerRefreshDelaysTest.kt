package com.faire.shipments.jobs

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.shipments.jobs.UpdateOrderShipmentJob.Companion.UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val STATUS_KEYWORD_TRACKING_CODE = "INTRANSITCODE"
private const val PLAIN_TRACKING_CODE = "PRO12345600k"

@TagProductArea(ProductArea.SHIPPING)
internal class TrackerRefreshDelaysTest {
    private val statusKeywordShipment = candidate(FulfillmentMethod.SHIP_ON_YOUR_OWN, STATUS_KEYWORD_TRACKING_CODE)
    private val plainShipment = candidate(FulfillmentMethod.SHIP_ON_YOUR_OWN, PLAIN_TRACKING_CODE)

    @ParameterizedTest
    @ValueSource(strings = [Env.STAGING2, Env.PRERELEASE])
    fun `groupByDelayHours refreshes status keyword codes immediately and delays the rest on staging`(envName: String) {
        val delays = TrackerRefreshDelays.groupByDelayHours(env(envName), listOf(statusKeywordShipment, plainShipment))

        assertThat(delays).isEqualTo(
            mapOf(
                0 to listOf(statusKeywordShipment.shipmentToken),
                UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS to listOf(plainShipment.shipmentToken),
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.PRODUCTION, Env.TOOLS, Env.TOOLS2, Env.DEVELOPMENT, Env.SANDBOX, Env.TEST])
    fun `groupByDelayHours delays status keyword codes outside staging`(envName: String) {
        val delays = TrackerRefreshDelays.groupByDelayHours(env(envName), listOf(statusKeywordShipment, plainShipment))

        assertThat(delays).isEqualTo(
            mapOf(
                UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS to listOf(
                    statusKeywordShipment.shipmentToken,
                    plainShipment.shipmentToken,
                ),
            ),
        )
    }

    @Test
    fun `groupByDelayHours delays the whole batch when any shipment has a delayed create`() {
        val shipWithFaireShipment = candidate(FulfillmentMethod.SHIP_WITH_FAIRE, PLAIN_TRACKING_CODE)

        val delays = TrackerRefreshDelays.groupByDelayHours(
            env(Env.PRODUCTION),
            listOf(shipWithFaireShipment, plainShipment),
        )

        assertThat(delays).isEqualTo(
            mapOf(
                UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS to listOf(
                    shipWithFaireShipment.shipmentToken,
                    plainShipment.shipmentToken,
                ),
            ),
        )
    }

    @Test
    fun `groupByDelayHours delays the batch when a shipment left out of the candidates has a delayed create`() {
        val shipWithFaireShipment = candidate(FulfillmentMethod.SHIP_WITH_FAIRE, PLAIN_TRACKING_CODE)

        val delays = TrackerRefreshDelays.groupByDelayHours(
            env = env(Env.PRODUCTION),
            candidates = listOf(shipWithFaireShipment),
            batchFulfillmentMethods = listOf(FulfillmentMethod.SHIP_WITH_FAIRE, FulfillmentMethod.SHIP_ON_YOUR_OWN),
        )

        assertThat(delays).isEqualTo(
            mapOf(UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS to listOf(shipWithFaireShipment.shipmentToken)),
        )
    }

    @Test
    fun `groupByDelayHours refreshes immediately when no shipment has a delayed create`() {
        val shipWithFaireShipment = candidate(FulfillmentMethod.SHIP_WITH_FAIRE, PLAIN_TRACKING_CODE)

        val delays = TrackerRefreshDelays.groupByDelayHours(env(Env.PRODUCTION), listOf(shipWithFaireShipment))

        assertThat(delays).isEqualTo(mapOf(0 to listOf(shipWithFaireShipment.shipmentToken)))
    }

    @Test
    fun `groupByDelayHours returns nothing for no candidates`() {
        assertThat(TrackerRefreshDelays.groupByDelayHours(env(Env.STAGING2), listOf())).isEmpty()
    }

    private fun candidate(fulfillmentMethod: FulfillmentMethod, trackingCode: String): TrackerRefreshCandidate {
        return TrackerRefreshCandidate(
            shipmentToken = Token.generate<SHIPMENT>(),
            fulfillmentMethod = fulfillmentMethod,
            trackingCode = trackingCode,
        )
    }

    private fun env(name: String): Env = RealEnv(name = name, infrastructureName = name)
}
