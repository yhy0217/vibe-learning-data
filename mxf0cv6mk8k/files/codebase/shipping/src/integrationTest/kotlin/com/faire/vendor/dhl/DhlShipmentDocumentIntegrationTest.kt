package com.faire.vendor.dhl

import com.faire.address.Country
import com.faire.common.toInputStream
import com.faire.core.http.OkHttpClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipping.TestShippingAppModule
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 * Integration test for the real [DhlShipmentDocumentApiClient] that interacts with DHL.
 *
 * This test requires DHL credentials in BackendConfigKey:
 *   DHL_API_URL (mock: https://api-mock.dhl.com/mydhlapi/)
 *   DHL_USERNAME
 *   DHL_PASSWORD
 *   DHL_ACCOUNT_NUMBER_NLD
 * Credentials are in 1Password.
 */
private val TEST_TRACKING_CODES = setOf("9356579890")
private const val FILE_PATH = "shipments/test.pdf"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@Disabled("Interacts with external production service")
internal class DhlShipmentDocumentIntegrationTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(ShippingDhlModule)
            }
        },
    ) {}

    @Inject
    private lateinit var dhlShipmentDocumentApiClient: DhlShipmentDocumentApiClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var s3Client: S3Client

    @BeforeEach
    fun setup() {
        s3Client.putDocument(FILE_PATH, FILE_PATH.toInputStream())
    }

    @Test
    fun `should upload all document types to DHL`() {
        val shipmentDocuments = ShipmentDocument.Type.entries.map { documentType ->
            ShipmentDocument(
                fileName = documentType.name,
                filePath = FILE_PATH,
                fileExtension = ShipmentDocument.Extension.PDF,
                type = documentType,
            )
        }
        val result = dhlShipmentDocumentApiClient.uploadDocuments(
            shipmentDocuments = shipmentDocuments,
            shipFromCountry = Country.NLD,
            trackingCodes = TEST_TRACKING_CODES,
            expectedShipDate = clock.currentDateTime(), // should be the date the label was created
        )

        for (trackingCode in TEST_TRACKING_CODES) {
            val batchResult = result.batchResults[trackingCode]
            assertThat(batchResult?.isSuccess).isTrue()
        }
        result.documentsResults.forEach { documentsResultEntry ->
            // Mock endpoint does not validate entries and have a success return
            // Update the assert if you are hitting production endpoint
            assertThat(documentsResultEntry.value.isSuccess).isTrue()
        }
    }
}
