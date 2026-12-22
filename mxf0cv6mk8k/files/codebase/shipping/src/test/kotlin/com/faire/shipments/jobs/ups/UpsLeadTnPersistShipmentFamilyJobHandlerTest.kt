package com.faire.shipments.jobs.ups

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.vendor.ups.UpsLeadTnShipmentFamilyPersister
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LEAD_TRACKING_NUMBER = "LEAD001"
private const val CHILD_TRACKING_NUMBER = "CHILD001"
private val INPUT_SHIPMENT_TOKEN: Token<SHIPMENT> = "sh_input".toToken()

@TagProductArea(ProductArea.SHIPPING)
internal class UpsLeadTnPersistShipmentFamilyJobHandlerTest {

    private val persister: UpsLeadTnShipmentFamilyPersister = mockk()
    private val shipmentOwnerRouter: ShipmentOwnerRouter = mockk(relaxed = true)
    private val handler = UpsLeadTnPersistShipmentFamilyJobHandler(persister, shipmentOwnerRouter)
    private val handledJobs = mutableListOf<UpsLeadTnPersistShipmentFamilyJob>()

    @BeforeEach
    fun setUp() {
        every { persister.persistShipmentFamily(any()) } answers { handledJobs.add(firstArg()) }
    }

    @Test
    fun `delegates a resolved job to the persister and returns done`() {
        val job = persistShipmentFamilyJob(resolved = resolvedFamily())

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(handledJobs).containsExactly(job)
    }

    @Test
    fun `skips the persister and returns done when the family is unresolved`() {
        val result = handler.handle(persistShipmentFamilyJob(resolved = null))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(handledJobs).isEmpty()
    }

    private fun persistShipmentFamilyJob(
        resolved: UpsLeadTnPersistShipmentFamilyJob.ResolvedFamily?,
    ): UpsLeadTnPersistShipmentFamilyJob = UpsLeadTnPersistShipmentFamilyJob(
        leadTrackingNumberFromCsv = LEAD_TRACKING_NUMBER,
        childTrackingNumbers = listOf(CHILD_TRACKING_NUMBER),
        nowMillis = 0L,
        resolved = resolved,
    )

    private fun resolvedFamily(): UpsLeadTnPersistShipmentFamilyJob.ResolvedFamily =
        UpsLeadTnPersistShipmentFamilyJob.ResolvedFamily(
            inputTrackingNumber = LEAD_TRACKING_NUMBER,
            inputShipment = UpsLeadTnPersistShipmentFamilyJob.InputShipment(
                token = INPUT_SHIPMENT_TOKEN,
                isShipWithFaire = true,
                fulfillmentMethodName = "THIRD_PARTY_BILLING",
                brandCurrencyCode = "USD",
                retailerCurrencyCode = "USD",
                brandOwnerToken = null,
                originAddressToken = null,
                destinationAddressToken = null,
            ),
            existingShipmentTokensByTrackingNumber = mapOf(),
        )
}
