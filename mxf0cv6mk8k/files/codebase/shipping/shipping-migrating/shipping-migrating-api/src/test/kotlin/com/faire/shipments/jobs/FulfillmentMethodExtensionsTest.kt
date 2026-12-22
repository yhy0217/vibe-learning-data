package com.faire.shipments.jobs

import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.shipments.jobs.UpdateOrderShipmentJob.Companion.UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.EnumSource.Mode.EXCLUDE
import org.junit.jupiter.params.provider.ValueSource

private const val STATUS_KEYWORD_TRACKING_CODE = "INTRANSITCODE"
private const val PLAIN_TRACKING_CODE = "PRO12345600k"

@TagProductArea(ProductArea.SHIPPING)
internal class FulfillmentMethodExtensionsTest {
    @ParameterizedTest
    @EnumSource(names = ["SHIP_WITH_FAIRE", "FULFILLMENT_METHOD_UNKNOWN"], mode = EXCLUDE)
    fun `hasDelayedCreateUpdate is true for the merchant-editable fulfillment methods`(method: FulfillmentMethod) {
        assertThat(method.hasDelayedCreateUpdate()).isTrue()
    }

    @ParameterizedTest
    @EnumSource(names = ["SHIP_WITH_FAIRE", "FULFILLMENT_METHOD_UNKNOWN"])
    fun `hasDelayedCreateUpdate is false for ship with Faire and unknown`(method: FulfillmentMethod) {
        assertThat(method.hasDelayedCreateUpdate()).isFalse()
    }

    @ParameterizedTest
    @EnumSource(names = ["SHIP_ON_YOUR_OWN", "AUTO_REIMBURSEMENT"])
    fun `isFulfilledByBrand is true for ship on your own and auto-reimbursement`(method: FulfillmentMethod) {
        assertThat(method.isFulfilledByBrand()).isTrue()
    }

    @ParameterizedTest
    @EnumSource(names = ["SHIP_ON_YOUR_OWN", "AUTO_REIMBURSEMENT"], mode = EXCLUDE)
    fun `isFulfilledByBrand is false for every other fulfillment method`(method: FulfillmentMethod) {
        assertThat(method.isFulfilledByBrand()).isFalse()
    }

    @ParameterizedTest
    @EnumSource(names = ["AUTO_REIMBURSEMENT", "THIRD_PARTY_BILLING"])
    fun `waitsOnCarrierData is true for auto-reimbursement and third-party billing`(method: FulfillmentMethod) {
        assertThat(method.waitsOnCarrierData()).isTrue()
    }

    @ParameterizedTest
    @EnumSource(names = ["AUTO_REIMBURSEMENT", "THIRD_PARTY_BILLING"], mode = EXCLUDE)
    fun `waitsOnCarrierData is false for every other fulfillment method`(method: FulfillmentMethod) {
        assertThat(method.waitsOnCarrierData()).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.STAGING2, Env.PRERELEASE])
    fun `trackerRefreshDelayHours skips the delay for staging fake tracking codes`(envName: String) {
        assertThat(
            FulfillmentMethod.SHIP_ON_YOUR_OWN.trackerRefreshDelayHours(env(envName), STATUS_KEYWORD_TRACKING_CODE),
        ).isEqualTo(0)
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.STAGING2, Env.PRERELEASE])
    fun `trackerRefreshDelayHours keeps the delay for real tracking codes on staging`(envName: String) {
        assertThat(FulfillmentMethod.SHIP_ON_YOUR_OWN.trackerRefreshDelayHours(env(envName), PLAIN_TRACKING_CODE))
            .isEqualTo(UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS)
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.PRODUCTION, Env.TOOLS, Env.TOOLS2, Env.DEVELOPMENT, Env.SANDBOX, Env.TEST])
    fun `trackerRefreshDelayHours keeps the delay for state-named tracking codes outside staging`(envName: String) {
        assertThat(
            FulfillmentMethod.SHIP_ON_YOUR_OWN.trackerRefreshDelayHours(env(envName), STATUS_KEYWORD_TRACKING_CODE),
        ).isEqualTo(UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS)
    }

    @ParameterizedTest
    @EnumSource(value = FulfillmentMethod::class, names = ["SHIP_WITH_FAIRE", "FULFILLMENT_METHOD_UNKNOWN"])
    fun `trackerRefreshDelayHours is zero for methods without a delayed create`(method: FulfillmentMethod) {
        assertThat(method.trackerRefreshDelayHours(env(Env.PRODUCTION), PLAIN_TRACKING_CODE)).isEqualTo(0)
    }

    private fun env(name: String): Env = RealEnv(name = name, infrastructureName = name)
}
