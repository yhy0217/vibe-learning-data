package com.faire.shipping.documents

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.common.toInputStream
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipments.documents.ShipmentDocumentService
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.documents.actions.UploadShippingDocumentsAction
import com.faire.shipping.users.BrandUserTester
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val DOCUMENT_WRITE_INVARIANT_KEYS = listOf("DbShipmentDocumentBatch", "DbShipmentDocument")
    .flatMap { entity ->
        listOf("not_in_scope", "not_explicit", "config_mismatch", "mismatch").map { check ->
            "migrating_entity_write_validator.$check.$entity"
        }
    }

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UploadShippingDocumentsActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule(useProbeOnlyMysqlTransactor = true)

    @Inject
    private lateinit var uploadShippingDocumentsAction: UploadShippingDocumentsAction

    @Inject
    private lateinit var shipmentDocumentService: ShipmentDocumentService

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var shippingDocumentTestUtils: ShippingDocumentTestUtils

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Test
    @RunJobs
    fun `upload-batch endpoint uploads a set of documents to s3`() {
        // Given
        val fileContent = "Test file content"
        val fileName = "Filename.pdf"

        val documentNames = listOf(fileName)

        val testBrandOrderToken = "bo_123".toToken<BRAND_ORDER>()
        val brandUserTester = brandUserTesterFactory.create()
        val brandToken = brandUserTester.getBrandToken()
        createBrandOrder(testBrandOrderToken, brandToken)

        // When
        brandUserTester.setUpSession()
        val response = shippingDocumentTestUtils.uploadShipmentDocumentBatch(
            brandOrderToken = testBrandOrderToken,
            documentTypes = documentNames.associateWith { ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN },
            documentStreams = listOf(fileContent.toInputStream()),
            documentNames = documentNames,
            documentMediaTypes = listOf("application/pdf".toMediaType()),
        )

        // Then
        assertThat(response).isNotNull()
        assertThat(response.batch).isNotNull()
        assertThat(response.batch!!.token).isNotNull()
        val batchToken = response.batch!!.token!!.toToken<SHIPMENT_DOCUMENT_BATCH>()

        // Manually create the shipment documents since the job handler doesn't exist yet
        // This simulates what ShipmentDocumentCreateJob would do
        // We need to discover what files were actually uploaded to S3
        val s3Prefix = "shipments/${testBrandOrderToken.id}/${batchToken.id}/"

        // List all files in S3 under this batch's prefix to find the actual uploaded filename
        val objectListing = s3Client.listObjects("documents", s3Prefix)
        val actualFilePath = objectListing.objectSummaries.single().key

        val documents = shipmentDocumentService.getDocuments(batchToken)

        assertThat(documents).hasSize(1)
        val document = documents.single()

        // Metadata validation
        with(document) {
            assertThat(fileExtension).isEqualTo(ShipmentDocument.Extension.PDF)
            assertThat(filePath).isEqualTo(actualFilePath)
            assertThat(type).isEqualTo(ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN)
            assertThat(isDeleted).isFalse()
            assertThat(this.fileName!!.startsWith(type!!.name.lowercase())).isTrue()
            assertThat(this.fileName!!.endsWith(fileExtension!!.name.lowercase())).isTrue()
            // type + _ + 8chars + . + ext
            assertThat(this.fileName).hasSize(type!!.name.length + 1 + 8 + 1 + fileExtension!!.name.length)
        }

        // Content validation
        s3Client.getDocument(fileName = document.filePath!!) { inputStream ->
            val content = String(inputStream.readAllBytes(), Charsets.UTF_8)
            assertThat(content).isEqualTo(fileContent)
        }
    }

    @Test
    fun `upload-batch should return bad request on invalid request params`() {
        assertThatThrownBy {
            val multipartBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("params", "invalid string")
                .build()

            val buffer = Buffer()
            multipartBody.writeTo(buffer)

            val multipartReader = MultipartReader(buffer, multipartBody.boundary)
            uploadShippingDocumentsAction.uploadShippingDocuments(multipartReader)
        }.isBadRequest("Invalid request params")
    }

    @Test
    fun `verifyOrderOwnership allows brand owner to upload documents`() {
        // Given
        val brandUserTester = brandUserTesterFactory.create()
        val brandToken = brandUserTester.getBrandToken()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        createBrandOrder(brandOrderToken, brandToken)

        // Set up session data with matching brand token
        brandUserTester.setUpSession()

        // When/Then: Upload should succeed without throwing
        assertUploadSucceeds(brandOrderToken)
    }

    @Test
    fun `verifyOrderOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to upload documents`() {
        // Given
        val brandToken = Token.generate<BRAND>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        createBrandOrder(brandOrderToken, brandToken)

        // Set up session data with employee capabilities
        shippingUserSessionTestFixture.setUpEmployeeUserSession()

        // When/Then: Upload should be unauthorized
        assertThatThrownBy {
            shippingDocumentTestUtils.uploadSingleDocument(brandOrderToken)
        }.isForbidden()
    }

    @Test
    fun `verifyOrderOwnership allows employee with BUY_SHIPPING_RATE capability to upload documents`() {
        // Given
        val brandToken = Token.generate<BRAND>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            token = brandOrderToken,
            brandToken = brandToken,
        )

        // Set up session data with employee capabilities
        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))

        // When/Then: Upload should succeed without throwing
        assertUploadSucceeds(brandOrderToken)
    }

    @Test
    fun `verifyOrderOwnership throws unauthorized when brand order not found`() {
        // Given
        val nonExistentBrandOrderToken = Token.generate<BRAND_ORDER>()

        // Set up session data
        val brandUserTester = brandUserTesterFactory.create()
        brandUserTester.setUpSession()

        // When/Then
        assertThatThrownBy {
            shippingDocumentTestUtils.uploadSingleDocument(nonExistentBrandOrderToken)
        }.isUnauthorized()
    }

    @Test
    fun `verifyOrderOwnership throws unauthorized when no session data`() {
        // Given
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val brandToken = Token.generate<BRAND>()

        createBrandOrder(brandOrderToken, brandToken)

        // When/Then
        assertThatThrownBy {
            shippingDocumentTestUtils.uploadSingleDocument(brandOrderToken)
        }.isUnauthorized()
    }

    @Test
    fun `verifyOrderOwnership throws exception when user doesn't own brand and lacks employee capabilities`() {
        // Given
        val ownerBrandUserTester = brandUserTesterFactory.create()
        val brandToken = ownerBrandUserTester.getBrandToken()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        createBrandOrder(brandOrderToken, brandToken)

        // Set up session data for a different brand (not the owner) with no capabilities
        val differentBrandUserTester = brandUserTesterFactory.create()
        differentBrandUserTester.setUpSession()

        // When/Then
        assertThatThrownBy {
            shippingDocumentTestUtils.uploadSingleDocument(brandOrderToken)
        }.hasMessageContaining("You are missing the following capabilities")
    }

    private fun createBrandOrder(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
    ) {
        shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            token = brandOrderToken,
            brandToken = brandToken,
        )
    }

    private fun assertUploadSucceeds(brandOrderToken: Token<BRAND_ORDER>) {
        val response = shippingDocumentTestUtils.uploadSingleDocument(brandOrderToken)
        assertThat(response).isNotNull()
        assertThat(response.batch).isNotNull()
    }
}
