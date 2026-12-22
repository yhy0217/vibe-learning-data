package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportRun
import com.faire.catalogs.bulk_products.service.AsyncExportCatalog
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchesFetcher
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKind
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver.ANNOTATED_FILE_NAME
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkSummary
import com.faire.catalogs.bulk_products.service.BulkProductExportContext
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTag
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val CHUNK_RESULT_URL = "https://www.faire.com/export-chunk"
private const val CHUNK_ERROR_MESSAGE = "Job retry limit exceeded"
private const val STARTING_KEY = "A"
private const val ENDING_KEY = "Z"
private const val BRAND_TAG_NAME = "Holiday"
private const val PRODUCT_TYPE_NAME = "Candles"
private const val OTHER_BRAND_TAG_NAME = "Other brand tag"

private object BulkProductExportBatchesFetcherTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class BulkProductExportBatchesFetcherTest {
    @MiskTestModule
    private val module = BulkProductExportBatchesFetcherTestModule

    @Inject
    private lateinit var fetcher: BulkProductExportBatchesFetcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory

    @Inject
    private lateinit var exportRunFactory: DbCatalogsBulkProductExportRun.Factory

    @Inject
    private lateinit var brandProductTagFactory: DbCatalogBrandProductTag.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private val userToken: Token<USER> = Token.generate()

    @Test
    fun `groups chunks by batch, newest batch first and chunks by chunk number`() {
        val brandToken = Token.generate<BRAND>()
        val olderBatchToken = seedExport(
            brandToken,
            listOf(BulkProductExportChunkStatus.SUCCEEDED, BulkProductExportChunkStatus.SUCCEEDED),
        )
        clock.advance(1, TimeUnit.HOURS)
        val newerBatchToken = seedExport(
            brandToken,
            listOf(
                BulkProductExportChunkStatus.SUCCEEDED,
                BulkProductExportChunkStatus.FAILED,
                BulkProductExportChunkStatus.PENDING,
            ),
        )

        val batches = fetcher.fetch(brandToken)

        assertThat(batches.map { it.batchOperationToken }).containsExactly(newerBatchToken, olderBatchToken)
        with(batches[0]) {
            assertThat(status).isEqualTo(BulkProductExportBatchStatus.FAILED)
            assertThat(requestedByUserToken).isEqualTo(userToken)
            assertThat(completedAt).isNull()
            assertThat(expiresAt).isNull()
            assertThat(chunks.map { it.chunkNumber }).containsExactly(0, 1, 2)
            assertThat(chunks.map { it.status }).containsExactly(
                BulkProductExportChunkStatus.SUCCEEDED,
                BulkProductExportChunkStatus.FAILED,
                BulkProductExportChunkStatus.PENDING,
            )
        }
        with(batches[1]) {
            assertThat(status).isEqualTo(BulkProductExportBatchStatus.COMPLETED)
            assertThat(chunks.map { it.chunkNumber }).containsExactly(0, 1)
            assertThat(expiresAt).isNotNull()
        }
    }

    @Test
    fun `catalog exports list their partitions by file name and product range`() {
        val brandToken = Token.generate<BRAND>()
        seedExport(brandToken, listOf(BulkProductExportChunkStatus.SUCCEEDED))

        with(fetcher.fetch(brandToken).single()) {
            assertThat(kind).isEqualTo(BulkProductExportChunkKind.CATALOG)
            assertThat(bulkProductImportRunToken).isNull()
            assertThat(chunks.single()).isEqualTo(
                BulkProductExportChunkSummary(
                    chunkNumber = 0,
                    status = BulkProductExportChunkStatus.SUCCEEDED,
                    fileName = AsyncExportCatalog.getFileName(0),
                    startingKey = STARTING_KEY,
                    endingKey = ENDING_KEY,
                ),
            )
        }
    }

    @Test
    fun `annotated file exports list their run and the annotated file without a product range`() {
        val brandToken = Token.generate<BRAND>()
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        transactor.callPrimary { session ->
            val itemToken = BulkProductExportChunkKindResolver.annotatedFileItemToken(runToken)
            val dbBatchOperation = batchOperationFactory.create(session, userToken, itemTokens = setOf(itemToken))
            dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = "",
                endingKey = "",
                chunkNumber = 0,
                documentId = "doc-0",
            )
        }

        with(fetcher.fetch(brandToken).single()) {
            assertThat(kind).isEqualTo(BulkProductExportChunkKind.ANNOTATED_FILE)
            assertThat(bulkProductImportRunToken).isEqualTo(runToken)
            assertThat(status).isEqualTo(BulkProductExportBatchStatus.IN_PROGRESS)
            assertThat(chunks.single()).isEqualTo(
                BulkProductExportChunkSummary(
                    chunkNumber = 0,
                    status = BulkProductExportChunkStatus.PENDING,
                    fileName = ANNOTATED_FILE_NAME,
                    startingKey = null,
                    endingKey = null,
                ),
            )
        }
    }

    @Test
    fun `only lists exports from the last 30 days`() {
        val brandToken = Token.generate<BRAND>()
        val batchOperationToken = seedExport(brandToken, listOf(BulkProductExportChunkStatus.SUCCEEDED))

        clock.advance(29, TimeUnit.DAYS)
        with(fetcher.fetch(brandToken).single()) {
            assertThat(this.batchOperationToken).isEqualTo(batchOperationToken)
            assertThat(status).isEqualTo(BulkProductExportBatchStatus.EXPIRED)
        }

        clock.advance(2, TimeUnit.DAYS)
        assertThat(fetcher.fetch(brandToken)).isEmpty()
    }

    @Test
    fun `excludes another brand's exports`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val batchOperationToken = seedExport(brandToken, listOf(BulkProductExportChunkStatus.PENDING))
        seedExport(otherBrandToken, listOf(BulkProductExportChunkStatus.SUCCEEDED))

        with(fetcher.fetch(brandToken).single()) {
            assertThat(this.batchOperationToken).isEqualTo(batchOperationToken)
            assertThat(status).isEqualTo(BulkProductExportBatchStatus.IN_PROGRESS)
        }
    }

    @Test
    fun `drops chunks whose batch operation no longer exists`() {
        val brandToken = Token.generate<BRAND>()
        val batchOperationToken = seedExport(brandToken, listOf(BulkProductExportChunkStatus.SUCCEEDED))
        transactor.callPrimary { session ->
            createChunk(session, brandToken, Token.generate(), chunkNumber = 0)
        }

        assertThat(fetcher.fetch(brandToken).map { it.batchOperationToken }).containsExactly(batchOperationToken)
    }

    @Test
    fun `attaches each batch's recorded context with labels for its own brand's filter tokens`() {
        val brandToken = Token.generate<BRAND>()
        val productTypeToken = serviceEventFixture.createTaxonomyType(name = PRODUCT_TYPE_NAME).token.id
        val (brandTagToken, otherBrandTagToken) = transactor.callPrimary { session ->
            val brandTag = brandProductTagFactory.create(session, name = BRAND_TAG_NAME, brandToken = brandToken)
            val otherBrandTag = brandProductTagFactory.create(session, name = OTHER_BRAND_TAG_NAME, brandToken = Token.generate())
            brandTag.token.id to otherBrandTag.token.id
        }
        val productFilters = BrandProductsFilterRequest(
            brandProductFilters = listOf(
                equalToFilter(ProductViewColumn.PRODUCT_TYPE, productTypeToken),
                equalToFilter(ProductViewColumn.BRAND_PRODUCT_TAG, brandTagToken),
                equalToFilter(ProductViewColumn.BRAND_PRODUCT_TAG, otherBrandTagToken),
            ),
        )
        val recordedBatchToken = seedExport(brandToken, listOf(BulkProductExportChunkStatus.SUCCEEDED))
        recordRun(recordedBatchToken, productFilters)
        clock.advance(1, TimeUnit.HOURS)
        val unrecordedBatchToken = seedExport(brandToken, listOf(BulkProductExportChunkStatus.SUCCEEDED))

        val contextsByBatchToken = fetcher.fetch(brandToken).associate { it.batchOperationToken to it.context }

        assertThat(contextsByBatchToken).isEqualTo(
            mapOf(
                recordedBatchToken to BulkProductExportContext(
                    includeUnpublished = true,
                    selectedProductCount = null,
                    productFilters = productFilters,
                    filterTokenLabels = mapOf(
                        productTypeToken to PRODUCT_TYPE_NAME,
                        brandTagToken to BRAND_TAG_NAME,
                    ),
                ),
                unrecordedBatchToken to null,
            ),
        )
    }

    @Test
    fun `leaves out recorded context when the setting is off`() {
        val brandToken = Token.generate<BRAND>()
        val batchOperationToken = seedExport(brandToken, listOf(BulkProductExportChunkStatus.SUCCEEDED))
        recordRun(batchOperationToken, productFilters = null)
        settingsMutator.writeSingleValue(ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204, false)

        assertThat(fetcher.fetch(brandToken).single().context).isNull()
    }

    private fun recordRun(batchOperationToken: Token<BATCH_OPERATION>, productFilters: BrandProductsFilterRequest?) {
        transactor.callPrimary { session ->
            exportRunFactory.create(
                session = session,
                batchOperationToken = batchOperationToken,
                includeUnpublished = true,
                selectedProductCount = null,
                productFilters = productFilters,
            )
        }
    }

    private fun equalToFilter(column: ProductViewColumn, token: String): BrandProductFilter {
        return BrandProductFilter(
            productViewColumn = column,
            type = BrandProductFilter.Type.STRING,
            comparator = BrandProductFilter.Comparator.EQUAL_TO,
            stringValue = token,
        )
    }

    private fun seedExport(
        brandToken: Token<BRAND>,
        chunkOutcomes: List<BulkProductExportChunkStatus>,
    ): Token<BATCH_OPERATION> {
        return transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken)
            chunkOutcomes.withIndex().reversed().forEach { (chunkNumber, outcome) ->
                val dbBulkProductExportChunk = createChunk(session, brandToken, dbBatchOperation.token, chunkNumber)
                val dbBatchOperationItem = batchOperationFactory.addItem(
                    session,
                    dbBatchOperation,
                    dbBulkProductExportChunk.batchOperationItemToken,
                )
                when (outcome) {
                    BulkProductExportChunkStatus.PENDING -> Unit
                    BulkProductExportChunkStatus.SUCCEEDED -> dbBatchOperationItem.complete(clock, CHUNK_RESULT_URL.toHttpUrl())
                    BulkProductExportChunkStatus.FAILED -> dbBatchOperationItem.fail(clock, CHUNK_ERROR_MESSAGE)
                }
            }
            dbBatchOperation.token
        }
    }

    private fun createChunk(
        session: WriteSession,
        brandToken: Token<BRAND>,
        batchOperationToken: Token<BATCH_OPERATION>,
        chunkNumber: Int,
    ): DbCatalogsBulkProductExportChunk {
        return dbBulkProductExportChunkFactory.create(
            session = session,
            batchOperationToken = batchOperationToken,
            batchOperationItemToken = "$batchOperationToken::$chunkNumber",
            brandToken = brandToken,
            userToken = userToken,
            startingKey = STARTING_KEY,
            endingKey = ENDING_KEY,
            chunkNumber = chunkNumber,
            documentId = "doc-$chunkNumber",
        )
    }
}
