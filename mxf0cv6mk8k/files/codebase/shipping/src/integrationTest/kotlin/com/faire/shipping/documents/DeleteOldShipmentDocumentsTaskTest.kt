package com.faire.shipping.documents

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentDocumentQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DeleteOldShipmentDocumentsTaskTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingDocumentTestUtils: ShippingDocumentTestUtils

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    @field:Named("documents-bucket-name")
    private lateinit var documentsBucketName: String

    private lateinit var shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>

    @BeforeEach
    fun setUp() {
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val brandToken = Token.generate<BRAND>()
        shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            token = brandOrderToken,
            brandToken = brandToken,
        )

        sessionDataProvider.set(user = shippingDocumentTestUtils.createBrandUserBasicUser(brandToken))
        val response = shippingDocumentTestUtils.uploadSingleDocument(brandOrderToken)
        shipmentDocumentBatchToken = response.batch!!.token!!.toToken()
    }

    @Test
    @RunJobs
    fun `deletes documents one year or older`() {
        val filePath = getSingleDocumentFilePath()
        assertThat(s3Client.getDocumentSize(filePath)).isNotNull()

        clock.advance(366, TimeUnit.DAYS)
        taskRunner.runTask<DeleteOldShipmentDocumentsTask>()

        assertThat(getSingleDocument().isDeleted).isTrue()
        assertThat(s3Client.getDocumentSize(filePath)).isNull()
    }

    @Test
    @RunJobs
    fun `does not delete documents younger than one year`() {
        val filePath = getSingleDocumentFilePath()

        clock.advance(364, TimeUnit.DAYS)
        taskRunner.runTask<DeleteOldShipmentDocumentsTask>()

        assertThat(getSingleDocument().isDeleted).isFalse()
        assertThat(s3Client.getDocumentSize(filePath)).isNotNull()
    }

    @Test
    @RunJobs
    fun `does not mark documents deleted when S3 deletion fails`() {
        amazonS3.throwOnDeleteObject(documentsBucketName, getSingleDocumentFilePath())
        clock.advance(366, TimeUnit.DAYS)
        taskRunner.runTask<DeleteOldShipmentDocumentsTask>()

        assertThat(getSingleDocument().isDeleted).isFalse()
        assertThat(TestErrorAppender.takeLastMessageContaining("Failed to delete file")).isNotNull()
    }

    private fun getSingleDocument() = transactor.callPrimaryReadOnly { session ->
        ShipmentDocumentQueries.findByBatchToken(session, shipmentDocumentBatchToken).single()
    }

    private fun getSingleDocumentFilePath(): String = getSingleDocument().filePath!!
}
