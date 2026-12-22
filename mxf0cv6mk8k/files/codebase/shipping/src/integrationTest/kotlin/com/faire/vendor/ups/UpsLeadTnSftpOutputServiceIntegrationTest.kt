package com.faire.vendor.ups

import com.faire.common.TokenType.SHIPMENT
import com.faire.common.sftp.FakeSftpClient
import com.faire.common.sftp.SftpClient
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackerAssociationQueries
import com.faire.shipments.jobs.ups.QueueUpsCustomSolutionInputShipmentsJob
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.ups.modules.ForUpsCustomSolution
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsLeadTnSftpOutputServiceIntegrationTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var service: UpsLeadTnSftpOutputService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    @field:ForUpsCustomSolution
    private lateinit var upsSftpClient: SftpClient

    private lateinit var sftpClient: FakeSftpClient

    private val now = DateTime(2024, 1, 15, 10, 0)

    @BeforeEach
    fun setUp() {
        sftpClient = upsSftpClient as FakeSftpClient
        clock.setNow(now)
    }

    @Test
    fun `setLastProcessedFile and listPendingFiles correctly track processed state`() {
        val files = listOf("OUT-20240101.csv", "OUT-20240102.csv", "OUT-20240103.csv")
        for (file in files) {
            sftpClient.put("/LeadTN/$file", csvWith("LEAD001,CHILD001"))
        }

        assertThat(service.listPendingFiles()).containsExactlyInAnyOrderElementsOf(files)

        service.setLastProcessedFile("OUT-20240101.csv")

        assertThat(service.listPendingFiles())
            .containsExactly("OUT-20240102.csv", "OUT-20240103.csv")
    }

    @Test
    fun `processFile writes tracker associations for each child`() {
        sftpClient.put("/LeadTN/OUT-20240101.csv", csvWith("LEAD001,CHILD001", "LEAD001,CHILD002"))

        val result = service.processFile("OUT-20240101.csv", now)

        assertThat(result).isTrue()

        transactor.callReplicaReadOnly { session ->
            val associations = ShipmentTrackerAssociationQueries.findByMasterTrackingCodeAndCarrier(
                session = session,
                masterTrackingCode = "LEAD001",
                carrier = ShipmentCarrier.UPS.easyPostName,
                cutoffDateTime = null,
            )
            assertThat(associations.map { it.childTrackingCode })
                .containsExactlyInAnyOrder("CHILD001", "CHILD002")
        }
    }

    @Test
    fun `processFile queues LeadTN input retry for partial output row`() {
        sftpClient.put("/LeadTN/OUT-20240101.csv", csvWith("LEAD001,CHILD001", ",CHILD002"))

        val result = service.processFile("OUT-20240101.csv", now)

        assertThat(result).isTrue()

        transactor.callReplicaReadOnly { session ->
            val pendingRetries = UpsSftpLeadTnInputShipmentQueries.findPendingByTrackingCodes(
                session = session,
                trackingCodes = listOf("CHILD002"),
            )
            assertThat(pendingRetries).hasSize(1)
            assertThat(pendingRetries.single().trackingCode).isEqualTo("CHILD002")
            assertThat(pendingRetries.single().isRetry).isTrue()
        }
    }

    @Test
    fun `processFile does not write duplicate tracker associations on reprocessing`() {
        sftpClient.put("/LeadTN/OUT-20240101.csv", csvWith("LEAD001,CHILD001", "LEAD001,CHILD002"))

        // Reprocessing the same file (e.g. a job redelivery) must not duplicate associations.
        service.processFile("OUT-20240101.csv", now)
        service.processFile("OUT-20240101.csv", now)

        transactor.callReplicaReadOnly { session ->
            val associations = ShipmentTrackerAssociationQueries.findByMasterTrackingCodeAndCarrier(
                session = session,
                masterTrackingCode = "LEAD001",
                carrier = ShipmentCarrier.UPS.easyPostName,
                cutoffDateTime = null,
            )
            assertThat(associations).hasSize(2) // one per child, no duplicates
            assertThat(associations.map { it.childTrackingCode })
                .containsExactlyInAnyOrder("CHILD001", "CHILD002")
        }
    }

    @Test
    fun `queueCustomSolutionInputShipments writes rows and is idempotent on redelivery`() {
        val shipmentToken = "sh_child".toToken<SHIPMENT>()
        val job = QueueUpsCustomSolutionInputShipmentsJob(
            nowMillis = now.millis,
            entries = listOf(QueueUpsCustomSolutionInputShipmentsJob.Entry("CHILD001", listOf(shipmentToken))),
        )

        service.queueCustomSolutionInputShipments(job)
        service.queueCustomSolutionInputShipments(job)

        transactor.callReplicaReadOnly { session ->
            val pending = UpsSftpInputShipmentQueries.findPendingByTrackingCodes(
                session = session,
                trackingCodes = listOf("CHILD001"),
            )
            assertThat(pending).hasSize(1)
            assertThat(pending.single().trackingCode).isEqualTo("CHILD001")
            assertThat(pending.single().shipmentToken).isEqualTo(shipmentToken)
        }
    }

    private fun csvWith(vararg dataRows: String): String =
        (listOf("Lead Tracking Number,Child Tracking Number") + dataRows).joinToString("\n")
}
