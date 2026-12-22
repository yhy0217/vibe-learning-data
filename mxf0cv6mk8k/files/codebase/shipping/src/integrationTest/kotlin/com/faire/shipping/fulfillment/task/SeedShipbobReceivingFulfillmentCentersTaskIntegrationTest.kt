package com.faire.shipping.fulfillment.task

import com.faire.address.FakeInternalAddressServiceApi
import com.faire.api.isUnavailable
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter.Companion.Status
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCenterQueries
import com.faire.shipping.fulfillment.service.shipbob.ShipbobKnownReceivingFulfillmentCenters
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val KNOWN_FULFILLMENT_CENTER_COUNT =
    ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS.size

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class SeedShipbobReceivingFulfillmentCentersTaskIntegrationTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalAddressServiceApi: FakeInternalAddressServiceApi

    @Inject
    private lateinit var dbFulfillmentCenterFactory: DbFulfillmentCenter.Factory

    @Test
    fun `creates known receiving hubs with address tokens`() {
        taskRunner.runTask<SeedShipbobReceivingFulfillmentCentersTask>()
        val addressCreateCount = internalAddressServiceApi.createAddressRequests.size
        taskRunner.runTask<SeedShipbobReceivingFulfillmentCentersTask>()

        val fulfillmentCenters = loadKnownFulfillmentCenters()
        assertThat(fulfillmentCenters).hasSize(KNOWN_FULFILLMENT_CENTER_COUNT)
        assertThat(internalAddressServiceApi.createAddressRequests).hasSize(addressCreateCount)
        assertThat(addressCreateCount).isEqualTo(KNOWN_FULFILLMENT_CENTER_COUNT)

        for (vendorFulfillmentCenter in ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS) {
            val fulfillmentCenter = fulfillmentCenters.single {
                it.externalFulfillmentCenterId == vendorFulfillmentCenter.externalId
            }
            with(fulfillmentCenter) {
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(displayName).isEqualTo(vendorFulfillmentCenter.name)
                assertThat(addressToken).isNotNull()
                assertThat(status).isEqualTo(Status.ACTIVE)
            }
        }

        val createdAddressByName = internalAddressServiceApi.createAddressRequests.associate { request ->
            val createdAddress = request.address!!
            createdAddress.name to createdAddress
        }
        for (vendorFulfillmentCenter in ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS) {
            with(createdAddressByName.getValue(vendorFulfillmentCenter.name)) {
                assertThat(address1).isEqualTo(vendorFulfillmentCenter.address1)
                assertThat(postalCode).isEqualTo(vendorFulfillmentCenter.zipCode)
                assertThat(country).isEqualTo("USA")
                assertThat(timeZone).isEqualTo("America/Chicago")
            }
        }
    }

    @Test
    fun `skips hubs that already exist without creating addresses`() {
        val existingVendorFulfillmentCenter = ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS.first()
        transactor.callPrimary { session ->
            dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = existingVendorFulfillmentCenter.externalId,
                displayName = existingVendorFulfillmentCenter.name,
                addressToken = null,
            )
        }

        taskRunner.runTask<SeedShipbobReceivingFulfillmentCentersTask>()

        assertThat(internalAddressServiceApi.createAddressRequests).hasSize(KNOWN_FULFILLMENT_CENTER_COUNT - 1)
        assertThat(
            internalAddressServiceApi.createAddressRequests.map { it.address!!.name },
        ).doesNotContain(existingVendorFulfillmentCenter.name)

        val skippedFulfillmentCenter = loadFulfillmentCenter(existingVendorFulfillmentCenter.externalId)
        assertThat(skippedFulfillmentCenter.addressToken).isNull()
        assertThat(loadKnownFulfillmentCenters()).hasSize(KNOWN_FULFILLMENT_CENTER_COUNT)
    }

    @Test
    fun `does not insert a hub when address HTTP fails`() {
        internalAddressServiceApi.failCreateAddress = true

        assertThatThrownBy {
            taskRunner.runTask<SeedShipbobReceivingFulfillmentCentersTask>()
        }.isUnavailable("Failed to call backend to create address")

        assertThat(loadKnownFulfillmentCenters()).isEmpty()
    }

    private fun loadKnownFulfillmentCenters(): List<LoadedFulfillmentCenter> {
        return ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS.mapNotNull { vendorFulfillmentCenter ->
            loadFulfillmentCenterOrNull(vendorFulfillmentCenter.externalId)
        }
    }

    private fun loadFulfillmentCenter(externalFulfillmentCenterId: String): LoadedFulfillmentCenter {
        return loadFulfillmentCenterOrNull(externalFulfillmentCenterId)!!
    }

    private fun loadFulfillmentCenterOrNull(externalFulfillmentCenterId: String): LoadedFulfillmentCenter? {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = externalFulfillmentCenterId,
            )?.let { dbFulfillmentCenter ->
                LoadedFulfillmentCenter(
                    externalFulfillmentCenterId = dbFulfillmentCenter.externalFulfillmentCenterId,
                    fulfillmentVendor = dbFulfillmentCenter.fulfillmentVendor,
                    displayName = dbFulfillmentCenter.displayName,
                    addressToken = dbFulfillmentCenter.addressToken,
                    status = dbFulfillmentCenter.status,
                )
            }
        }
    }
}

private data class LoadedFulfillmentCenter(
    val externalFulfillmentCenterId: String,
    val fulfillmentVendor: FulfillmentVendor,
    val displayName: String?,
    val addressToken: Token<ADDRESS>?,
    val status: Status,
)
