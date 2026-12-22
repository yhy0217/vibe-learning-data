package com.faire.vendor.ups

import com.faire.address.Country
import com.faire.api.isInstanceOf
import com.faire.common.toInputStream
import com.faire.core.http.OkHttpClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.ups.api.UpsDocumentsApiException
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
 * Integration test for the real [UpsShipmentDocumentApiClient] that interacts with UPS.
 *
 * This test requires UPS credentials in BackendConfigKey:
 *      UPS_CLIENT_ID_GBR
 *      UPS_CLIENT_SECRET_GBR
 *      UPS_ACCOUNT_NUMBER_GBR
 *      UPS_API_URL
 * Credentials are in 1Password.
 */
private val TEST_TRACKING_CODES = setOf("1ZXXXXXX6767887194", "1ZXXXXXX6767887195")
private const val FILE_PATH = "shipments/test.pdf"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@Disabled("Interacts with external production service")
internal class UpsShipmentDocumentIntegrationTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(ShippingUpsModule)
            }
        },
    ) {}

    @Inject
    private lateinit var upsShipmentDocumentApiClient: UpsShipmentDocumentApiClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var s3Client: S3Client

    @BeforeEach
    fun setup() {
        s3Client.putDocument(FILE_PATH, FILE_PATH.toInputStream())
    }

    @Test
    fun `should upload all document types to UPS`() {
        val shipmentDocuments = ShipmentDocument.Type.entries.map { documentType ->
            ShipmentDocument(
                fileName = documentType.name,
                filePath = FILE_PATH,
                fileExtension = ShipmentDocument.Extension.PDF,
                type = documentType,
            )
        }
        val result = upsShipmentDocumentApiClient.uploadDocuments(
            shipmentDocuments = shipmentDocuments,
            shipFromCountry = Country.GBR,
            trackingCodes = TEST_TRACKING_CODES,
            expectedShipDate = clock.currentDateTime().plusDays(1),
        )

        for (trackingCode in TEST_TRACKING_CODES) {
            with(result.batchResults.getValue(trackingCode)) {
                assertThat(isSuccess).isTrue()
                assertThat(getOrNull()?.id).isNotNull()
            }
        }
        result.documentsResults.forEach { documentsResultEntry ->
            when (documentsResultEntry.key.type) {
                ShipmentDocument.Type.TYPE_UNKNOWN -> {
                    with(documentsResultEntry.value) {
                        assertThat(isSuccess).isFalse()
                        assertThat(exceptionOrNull())
                            .isInstanceOf<UpsDocumentsApiException>()
                            .extracting("errorType")
                            .isEqualTo(UpsDocumentsApiException.ErrorType.INVALID_DOC_TYPE)
                    }
                }
                else -> {
                    with(documentsResultEntry.value) {
                        assertThat(isSuccess).isTrue()
                        assertThat(getOrNull()?.id).isNotNull()
                    }
                }
            }
        }
    }

    @Test
    fun `should upload all extensions to UPS`() {
        val shipmentDocuments = ShipmentDocument.Extension.entries.map { extension ->
            ShipmentDocument(
                fileName = extension.name,
                filePath = FILE_PATH,
                fileExtension = extension,
                type = ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN,
            )
        }
        val result = upsShipmentDocumentApiClient.uploadDocuments(
            shipmentDocuments = shipmentDocuments,
            shipFromCountry = Country.GBR,
            trackingCodes = TEST_TRACKING_CODES,
            expectedShipDate = clock.currentDateTime().plusDays(1),
        )

        for (trackingCode in TEST_TRACKING_CODES) {
            with(result.batchResults.getValue(trackingCode)) {
                assertThat(isSuccess).isTrue()
                assertThat(getOrNull()?.id).isNotNull()
            }
        }
        result.documentsResults.forEach { documentsResultEntry ->
            when (documentsResultEntry.key.fileExtension) {
                ShipmentDocument.Extension.EXTENSION_UNKNOWN -> {
                    with(documentsResultEntry.value) {
                        assertThat(isSuccess).isFalse()
                        assertThat(exceptionOrNull())
                            .isInstanceOf<UpsDocumentsApiException>()
                            .extracting("errorType")
                            .isEqualTo(UpsDocumentsApiException.ErrorType.INVALID_FILE_FORMAT)
                    }
                }
                else -> {
                    with(documentsResultEntry.value) {
                        assertThat(isSuccess).isTrue()
                        assertThat(getOrNull()?.id).isNotNull()
                    }
                }
            }
        }
    }

    @Test
    fun `should fail to push when no documents are uploaded successfully`() {
        val shipmentDocuments = listOf(
            ShipmentDocument(
                fileName = ShipmentDocument.Type.TYPE_UNKNOWN.name,
                filePath = FILE_PATH,
                fileExtension = ShipmentDocument.Extension.PDF,
                type = ShipmentDocument.Type.TYPE_UNKNOWN,
            ),
        )
        val result = upsShipmentDocumentApiClient.uploadDocuments(
            shipmentDocuments = shipmentDocuments,
            shipFromCountry = Country.GBR,
            trackingCodes = TEST_TRACKING_CODES,
            expectedShipDate = clock.currentDateTime().plusDays(1),
        )

        for (trackingCode in TEST_TRACKING_CODES) {
            with(result.batchResults.getValue(trackingCode)) {
                assertThat(isSuccess).isFalse()
                assertThat(exceptionOrNull())
                    .isInstanceOf<UpsDocumentsApiException>()
                    .extracting("errorType")
                    .isEqualTo(UpsDocumentsApiException.ErrorType.INVALID_DOC_ID)
            }
        }

        assertThat(result.documentsResults.entries).hasSize(1)
        with(result.documentsResults.entries.first()) {
            assertThat(value.isSuccess).isFalse()
            assertThat(value.exceptionOrNull())
                .isInstanceOf<UpsDocumentsApiException>()
                .extracting("errorType")
                .isEqualTo(UpsDocumentsApiException.ErrorType.INVALID_DOC_TYPE)
        }
    }
}
