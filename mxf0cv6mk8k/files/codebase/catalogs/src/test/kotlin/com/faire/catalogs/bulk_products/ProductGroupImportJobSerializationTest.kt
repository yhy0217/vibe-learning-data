package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.ExpressQueueProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.common.toToken
import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeConfigVars
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.google.gson.Gson
import com.google.inject.Guice
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MESSAGE_WITHOUT_ASSIGNED_IMAGES =
    """{"batch_operation_token":{"token_type":"BATCH_OPERATION","id":"bat_abc123"},""" +
        """"brand_token":{"token_type":"BRAND","id":"b_abc123"},""" +
        """"chunk_metadata":{"chunk_key":"batman cape","row_numbers":[4,5]},""" +
        """"document_id":"2016/01/01/bipr_abc123/rand","import_run_id":"42","import_type":"BULK_UPLOADER",""" +
        """"locale_key":{"language":"ENG"},""" +
        """"product_csv_byte_range":{"first":0,"last":99,"step":1},""" +
        """"run_token":{"token_type":"BULK_PRODUCT_IMPORT_RUN","id":"bipr_abc123"},""" +
        """"submitted_by_user_token":{"token_type":"USER","id":"u_abc123"}}"""

private val ASSIGNED_IMAGES = listOf(
    AssignedImage(
        key = "batman-cape.jpg",
        rowNumber = 4,
        slot = AssignedImage.PRODUCT_SLOT,
        matcherName = AssignedImage.PRODUCT_NAME_MATCHER_NAME,
        stayDraft = false,
    ),
    AssignedImage(
        key = "bc-01_2.jpg",
        rowNumber = 4,
        slot = AssignedImage.PRODUCT_SLOT,
        matcherName = "SKU",
        stayDraft = true,
    ),
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductGroupImportJobSerializationTest {
    private val gson: Gson = Guice.createInjector(TestGsonModule).getInstance(Gson::class.java)

    @Test
    fun `a product group job published before assigned images existed reads with none`() {
        val job = gson.fromJson(MESSAGE_WITHOUT_ASSIGNED_IMAGES, ProductGroupImportJob::class.java)

        assertThat(job).isEqualTo(productGroupImportJob(assignedImages = null))
    }

    @Test
    fun `an express queue job published before assigned images existed reads with none`() {
        val job = gson.fromJson(MESSAGE_WITHOUT_ASSIGNED_IMAGES, ExpressQueueProductGroupImportJob::class.java)

        assertThat(job).isEqualTo(expressQueueProductGroupImportJob(assignedImages = null))
    }

    @Test
    fun `a job without assigned images is written exactly as before the field existed`() {
        assertThat(gson.toJson(productGroupImportJob(assignedImages = null))).isEqualTo(MESSAGE_WITHOUT_ASSIGNED_IMAGES)
        assertThat(gson.toJson(expressQueueProductGroupImportJob(assignedImages = null)))
            .isEqualTo(MESSAGE_WITHOUT_ASSIGNED_IMAGES)
    }

    @Test
    fun `a product group job with assigned images round trips unchanged`() {
        val job = productGroupImportJob(assignedImages = ASSIGNED_IMAGES)

        assertThat(gson.fromJson(gson.toJson(job), ProductGroupImportJob::class.java)).isEqualTo(job)
    }

    @Test
    fun `an express queue job with assigned images round trips unchanged`() {
        val job = expressQueueProductGroupImportJob(assignedImages = ASSIGNED_IMAGES)

        assertThat(gson.fromJson(gson.toJson(job), ExpressQueueProductGroupImportJob::class.java)).isEqualTo(job)
    }

    @Test
    fun `a job carrying a property from a newer version reads as if it were absent`() {
        val message = withExtraProperties(""""a_newer_property":{"x":1}""")

        assertThat(gson.fromJson(message, ProductGroupImportJob::class.java))
            .isEqualTo(productGroupImportJob(assignedImages = null))
        assertThat(gson.fromJson(message, ExpressQueueProductGroupImportJob::class.java))
            .isEqualTo(expressQueueProductGroupImportJob(assignedImages = null))
    }

    @Test
    fun `a job carrying a slot from a newer version reads with that slot kept`() {
        val message = withExtraProperties(
            """"assigned_images":[{"key":"bc-01.jpg","row_number":4,"slot":"A_NEWER_SLOT",""" +
                """"matcher_name":"SKU","stay_draft":false}]""",
        )

        val job = gson.fromJson(message, ProductGroupImportJob::class.java)

        assertThat(job).isEqualTo(
            productGroupImportJob(
                assignedImages = listOf(
                    AssignedImage(
                        key = "bc-01.jpg",
                        rowNumber = 4,
                        slot = "A_NEWER_SLOT",
                        matcherName = "SKU",
                        stayDraft = false,
                    ),
                ),
            ),
        )
    }

    private fun withExtraProperties(properties: String): String {
        return "${MESSAGE_WITHOUT_ASSIGNED_IMAGES.removeSuffix("}")},$properties}"
    }

    private fun productGroupImportJob(assignedImages: List<AssignedImage>?): ProductGroupImportJob {
        return ProductGroupImportJob(
            brandToken = "b_abc123".toToken(),
            runToken = "bipr_abc123".toToken(),
            importRunId = Id.of<DbCatalogsBulkProductImportRun>(42),
            importType = ImportType.BULK_UPLOADER,
            documentId = "2016/01/01/bipr_abc123/rand",
            localeKey = LocaleKey.ENGLISH,
            submittedByUserToken = "u_abc123".toToken(),
            batchOperationToken = "bat_abc123".toToken(),
            productCsvByteRange = 0L..99L,
            chunkMetadata = ChunkMetadata(chunkKey = "batman cape", rowNumbers = listOf(4, 5)),
            productCreationSource = null,
            assignedImages = assignedImages,
        )
    }

    private fun expressQueueProductGroupImportJob(
        assignedImages: List<AssignedImage>?,
    ): ExpressQueueProductGroupImportJob {
        val job = productGroupImportJob(assignedImages)
        return ExpressQueueProductGroupImportJob(
            brandToken = job.brandToken,
            runToken = job.runToken,
            importRunId = job.importRunId,
            importType = job.importType,
            documentId = job.documentId,
            localeKey = job.localeKey,
            submittedByUserToken = job.submittedByUserToken,
            batchOperationToken = job.batchOperationToken,
            productCsvByteRange = job.productCsvByteRange,
            chunkMetadata = job.chunkMetadata,
            productCreationSource = job.productCreationSource,
            assignedImages = job.assignedImages,
        )
    }
}

private object TestGsonModule : KAbstractModule() {
    override fun configure() {
        bind<ConfigVars>().toInstance(FakeConfigVars())
        install(BaseGsonTypeAdapterModule())
    }
}
