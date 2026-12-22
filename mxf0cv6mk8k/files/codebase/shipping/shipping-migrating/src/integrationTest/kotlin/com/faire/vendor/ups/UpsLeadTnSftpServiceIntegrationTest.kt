package com.faire.vendor.ups

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.sftp.FakeSftpClient
import com.faire.common.sftp.SftpClient
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipmentSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.vendor.ups.UpsLeadTnSftpService.Companion.LEAD_TN_INPUT_PATH
import com.faire.vendor.ups.metrics.UpsLeadTnInputUniqueRetryMetric
import com.faire.vendor.ups.modules.ForUpsCustomSolution
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val DELAY_HOURS = 3

@ExtendWith(TestMetricsExtension::class)
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsLeadTnSftpServiceIntegrationTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var service: UpsLeadTnSftpService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var dbUpsSftpLeadTnInputShipmentFactory: DbUpsSftpLeadTnInputShipment.Factory

    @Inject
    @field:ForUpsCustomSolution
    private lateinit var upsSftpClient: SftpClient

    private lateinit var sftpClient: FakeSftpClient

    // Frozen at TestClock's default "now" so all relative time math in this test (cutoffTime,
    // dueAt comparisons, sentAt assertions) anchors against a single point.
    private lateinit var now: DateTime
    private lateinit var pastDueAt: DateTime

    @BeforeEach
    fun setUp() {
        sftpClient = upsSftpClient as FakeSftpClient
        sftpClient.reset()
        now = clock.currentDateTime()
        pastDueAt = now.minusHours(DELAY_HOURS + 1)
        settingsMutator.writeSingleValue(
            ShipmentSetting.UPS_LEAD_TN_SFTP_INPUT_UPLOAD_DELAY_HOURS,
            DELAY_HOURS,
        )
    }

    @Test
    fun `sendLeadTnInputFile writes pending tracking codes with LF line endings and no quotes`() {
        transactor.callPrimary { session ->
            val shipment1 = createShipment(
                session = session,
                trackingCode = "1Z9999AA0123456789",
                trackingCodeHasAssociatedShipments = null,
            )
            val shipment2 = createShipment(
                session = session,
                trackingCode = "1Z9999AA0123456790",
                trackingCodeHasAssociatedShipments = null,
            )
            createPendingLeadTn(session, "1Z9999AA0123456789", shipment1.token)
            createPendingLeadTn(session, "1Z9999AA0123456790", shipment2.token)
        }

        service.sendLeadTnInputFile()

        val uploads = sftpClient.uploads
        assertThat(uploads).hasSize(1)
        val (filename, content) = uploads.entries.single()
        assertThat(filename).startsWith(LEAD_TN_INPUT_PATH).endsWith(".csv")

        // LF (no CR) line endings, no surrounding quotes — UPS LeadTN's intake format.
        assertThat(content).doesNotContain("\"").doesNotContain("\r")
        val lines = content.split("\n")
        assertThat(lines).hasSize(4) // header + 2 rows + trailing empty after final \n
        assertThat(lines[0]).isEqualTo("TRACKING_CODE")
        assertThat(lines.subList(1, 3)).containsExactlyInAnyOrder(
            "1Z9999AA0123456789",
            "1Z9999AA0123456790",
        )
        assertThat(lines.last()).isEmpty()
    }

    @Test
    fun `sendLeadTnInputFile does not write entries that are still inside the delay window`() {
        transactor.callPrimary { session ->
            // Pending but dueAt is too recent — falls inside the delay window.
            dbUpsSftpLeadTnInputShipmentFactory.create(
                session = session,
                trackingCode = "1Z9999AA0123456789",
                dueAt = now.minusMinutes(1),
            )
        }

        service.sendLeadTnInputFile()

        assertThat(sftpClient.uploads).isEmpty()
        assertThat(pendingTrackingCodesInQueue()).containsExactly("1Z9999AA0123456789")
    }

    @Test
    fun `sendLeadTnInputFile transitions every processed entry out of PENDING with the right terminal state`() {
        // End-to-end coverage of the partition → CSV → queue-state transition flow. The pure
        // skip-decision logic itself is unit-tested in [UpsLeadTnSkipDeciderTest]; this test
        // confirms the service wires it through to (a) the CSV body and (b) the queue row's
        // terminal state.
        val skippedTrackingCode = "1Z9999AA0000000001"
        val sentTrackingCode = "1Z9999AA0000000002"

        transactor.callPrimary { session ->
            val skippedShipment = createShipment(
                session = session,
                trackingCode = skippedTrackingCode,
                trackingCodeHasAssociatedShipments = false,
            )
            val sentShipment = createShipment(
                session = session,
                trackingCode = sentTrackingCode,
                trackingCodeHasAssociatedShipments = null,
            )
            createPendingLeadTn(session, skippedTrackingCode, skippedShipment.token)
            createPendingLeadTn(session, sentTrackingCode, sentShipment.token)
        }

        service.sendLeadTnInputFile()

        // Only the non-skipped tracking code reaches the SFTP upload.
        val (_, content) = sftpClient.uploads.entries.single()
        assertThat(content)
            .contains(sentTrackingCode)
            .doesNotContain(skippedTrackingCode)

        // Both entries leave PENDING — skipped ones are *not* left orphaned.
        assertThat(pendingTrackingCodesInQueue()).isEmpty()

        val entriesByTrackingCode = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbUpsSftpLeadTnInputShipmentTable) { _ -> }
                .list()
                .associateBy { it.trackingCode }
        }
        val sentEntry = entriesByTrackingCode.getValue(sentTrackingCode)
        assertThat(sentEntry.state).isEqualTo(DbUpsSftpLeadTnInputShipment.State.SENT)
        assertThat(sentEntry.sentAt).isEqualTo(now)

        val skippedEntry = entriesByTrackingCode.getValue(skippedTrackingCode)
        assertThat(skippedEntry.state).isEqualTo(DbUpsSftpLeadTnInputShipment.State.SKIPPED)
        assertThat(skippedEntry.sentAt).isNull()
    }

    @Test
    fun `sendLeadTnInputFile logs an error but still uploads when no matching shipment exists`() {
        // The queue row is created from a real shipment, so this branch represents a bug
        // (e.g. the shipment was deleted or its tracking code was overwritten between
        // queueing and processing). Surface it as an error but still ship the row — the
        // tracking code deserves its UPS lookup.
        val orphanedTrackingCode = "1Z9999AA0000000099"

        transactor.callPrimary { session ->
            createPendingLeadTn(session, orphanedTrackingCode)
        }

        service.sendLeadTnInputFile()

        val (_, content) = sftpClient.uploads.entries.single()
        assertThat(content).contains(orphanedTrackingCode)
        assertThat(TestErrorAppender.takeLastMessage())
            .contains("No shipment found for queued LeadTN tracking code")
    }

    @Test
    fun `sendLeadTnInputFile records unique retry metric for first retry upload within 3-day window`() {
        val retryTrackingCode = "1Z9999AA0000000101"

        transactor.callPrimary { session ->
            createRecentOriginalLeadTnSubmission(session, retryTrackingCode)
            createPendingLeadTnRetry(session, retryTrackingCode)
            createShipment(
                session = session,
                trackingCode = retryTrackingCode,
                trackingCodeHasAssociatedShipments = null,
            )
        }

        service.sendLeadTnInputFile()

        assertThatMetric(UpsLeadTnInputUniqueRetryMetric).withAnyLabels().hasCountOf(1)
    }

    @Test
    fun `sendLeadTnInputFile does not record unique retry metric for subsequent retry uploads`() {
        val retryTrackingCode = "1Z9999AA0000000102"

        transactor.callPrimary { session ->
            createRecentOriginalLeadTnSubmission(session, retryTrackingCode)

            val priorRetry = dbUpsSftpLeadTnInputShipmentFactory.create(
                session = session,
                trackingCode = retryTrackingCode,
                dueAt = pastDueAt,
                isRetry = true,
            )
            priorRetry.setSent(now.minusHours(1))
            session.update(priorRetry)

            createPendingLeadTnRetry(session, retryTrackingCode)
            createShipment(
                session = session,
                trackingCode = retryTrackingCode,
                trackingCodeHasAssociatedShipments = null,
            )
        }

        service.sendLeadTnInputFile()

        assertThatMetric(UpsLeadTnInputUniqueRetryMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `sendLeadTnInputFile does not record unique retry metric for original submissions`() {
        val originalTrackingCode = "1Z9999AA0000000103"

        transactor.callPrimary { session ->
            createPendingLeadTn(session, originalTrackingCode)
            createShipment(
                session = session,
                trackingCode = originalTrackingCode,
                trackingCodeHasAssociatedShipments = null,
            )
        }

        service.sendLeadTnInputFile()

        assertThatMetric(UpsLeadTnInputUniqueRetryMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `sendLeadTnInputFile strips all whitespace from tracking codes including internal spaces`() {
        // UPS display-format codes (e.g. "1Z VK7 833 03 1524 5358") have internal spaces that
        // pass StrictUpsTrackingCodeValidator (which strips whitespace before regex matching)
        // but must be normalized before being written to the CSV.
        val rawTrackingCode = "1Z VK7 833 03 1524 5358"
        val normalizedTrackingCode = "1ZVK78330315245358"

        transactor.callPrimary { session ->
            createPendingLeadTn(session, rawTrackingCode)
            createShipment(
                session = session,
                trackingCode = rawTrackingCode,
                trackingCodeHasAssociatedShipments = null,
            )
        }

        service.sendLeadTnInputFile()

        val (_, content) = sftpClient.uploads.entries.single()
        assertThat(content).contains(normalizedTrackingCode)
        assertThat(content).doesNotContain(rawTrackingCode)
    }

    @Test
    fun `sendLeadTnInputFile matches shipments via shipment_token when queue row is linked`() {
        val rawTrackingCode = "1Z VK7 833 03 1524 5358"
        val normalizedTrackingCode = "1ZVK78330315245358"

        transactor.callPrimary { session ->
            val shipment = createShipment(
                session = session,
                trackingCode = rawTrackingCode,
                trackingCodeHasAssociatedShipments = null,
            )
            createPendingLeadTn(session, rawTrackingCode, shipment.token)
        }

        service.sendLeadTnInputFile()

        val (_, content) = sftpClient.uploads.entries.single()
        assertThat(content).contains(normalizedTrackingCode)
        assertThat(pendingTrackingCodesInQueue()).isEmpty()
    }

    @Test
    fun `sendLeadTnInputFile falls back to normalized tracking code lookup when shipment_token is null`() {
        val rawTrackingCode = "1Z VK7 833 03 1524 5358"
        val normalizedTrackingCode = "1ZVK78330315245358"

        transactor.callPrimary { session ->
            createPendingLeadTn(session, rawTrackingCode)
            createShipment(
                session = session,
                trackingCode = rawTrackingCode,
                trackingCodeHasAssociatedShipments = null,
            )
        }

        service.sendLeadTnInputFile()

        val (_, content) = sftpClient.uploads.entries.single()
        assertThat(content).contains(normalizedTrackingCode)

        assertThat(pendingTrackingCodesInQueue()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val entry = session.createYawnCriteria(DbUpsSftpLeadTnInputShipmentTable) { entity ->
                addEq(entity.state, DbUpsSftpLeadTnInputShipment.State.SENT)
            }.uniqueResult()!!
            assertThat(entry.trackingCode).isEqualTo(normalizedTrackingCode)
            assertThat(entry.sentAt).isEqualTo(now)
        }
    }

    private fun createPendingLeadTn(
        session: WriteSession,
        trackingCode: String,
        shipmentToken: Token<SHIPMENT>? = null,
    ): DbUpsSftpLeadTnInputShipment {
        return dbUpsSftpLeadTnInputShipmentFactory.create(
            session = session,
            trackingCode = trackingCode,
            shipmentToken = shipmentToken,
            dueAt = pastDueAt,
        )
    }

    private fun createPendingLeadTnRetry(
        session: WriteSession,
        trackingCode: String,
    ): DbUpsSftpLeadTnInputShipment {
        return dbUpsSftpLeadTnInputShipmentFactory.create(
            session = session,
            trackingCode = trackingCode,
            dueAt = pastDueAt,
            isRetry = true,
        )
    }

    private fun createRecentOriginalLeadTnSubmission(
        session: WriteSession,
        trackingCode: String,
    ): DbUpsSftpLeadTnInputShipment {
        val original = dbUpsSftpLeadTnInputShipmentFactory.create(
            session = session,
            trackingCode = trackingCode,
            dueAt = pastDueAt,
        )
        original.setSent(now.minusHours(2))
        session.update(original)
        return original
    }

    private fun createShipment(
        session: WriteSession,
        trackingCode: String,
        trackingCodeHasAssociatedShipments: Boolean?,
        trackingCodeUpdatedAt: DateTime = now,
    ): DbShippingShipment {
        val shipment = dbShippingShipmentFactory.create(
            session = session,
            trackingCode = trackingCode,
            trackingCodeUpdatedAt = trackingCodeUpdatedAt,
            provider = ShipmentCarrier.UPS,
        )
        shipment.trackingCodeHasAssociatedShipments = trackingCodeHasAssociatedShipments
        session.update(shipment)
        return shipment
    }

    private fun pendingTrackingCodesInQueue(): List<String> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbUpsSftpLeadTnInputShipmentTable) { entity ->
                addEq(entity.state, DbUpsSftpLeadTnInputShipment.State.PENDING)
            }.list().map { it.trackingCode }
        }
    }
}
