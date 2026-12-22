package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.AsyncExportCatalog
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKind
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver.ANNOTATED_FILE_NAME
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private const val CHUNK_NUMBER = 3

@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class BulkProductExportChunkKindResolverTest {
    private val catalogItemToken = "${Token.generate<BATCH_OPERATION>().id}::$CHUNK_NUMBER"
    private val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()

    @Test
    fun `catalog partition item tokens are catalog chunks named by their chunk number`() {
        assertThat(BulkProductExportChunkKindResolver.resolveKind(catalogItemToken)).isEqualTo(BulkProductExportChunkKind.CATALOG)
        assertThat(BulkProductExportChunkKindResolver.annotatedFileRunToken(catalogItemToken)).isNull()
        assertThat(BulkProductExportChunkKindResolver.resolveFileName(catalogItemToken, CHUNK_NUMBER))
            .isEqualTo(AsyncExportCatalog.getFileName(CHUNK_NUMBER))
    }

    @Test
    fun `annotated file item tokens carry the run token and the annotated file name`() {
        val itemToken = BulkProductExportChunkKindResolver.annotatedFileItemToken(runToken)

        assertThat(BulkProductExportChunkKindResolver.resolveKind(itemToken)).isEqualTo(BulkProductExportChunkKind.ANNOTATED_FILE)
        assertThat(BulkProductExportChunkKindResolver.annotatedFileRunToken(itemToken)).isEqualTo(runToken)
        assertThat(BulkProductExportChunkKindResolver.resolveFileName(itemToken, CHUNK_NUMBER)).isEqualTo(ANNOTATED_FILE_NAME)
    }

    @Test
    fun `bulk add products item tokens carry the request date and chunk number`() {
        val requestedAt = DateTime(2026, 12, 2, 23, 0, DateTimeZone.UTC)

        assertThat(BulkProductExportChunkKindResolver.collectionBulkAddProductsItemToken(requestedAt, CHUNK_NUMBER))
            .isEqualTo("collection-bulk-add-products::2026-12-02::$CHUNK_NUMBER")
    }

    @Test
    fun `bulk add products item tokens are bulk add products chunks named by their request date and chunk number`() {
        val itemToken = "collection-bulk-add-products::2026-12-02::$CHUNK_NUMBER"

        assertThat(BulkProductExportChunkKindResolver.resolveKind(itemToken))
            .isEqualTo(BulkProductExportChunkKind.COLLECTION_BULK_ADD_PRODUCTS)
        assertThat(BulkProductExportChunkKindResolver.annotatedFileRunToken(itemToken)).isNull()
        assertThat(BulkProductExportChunkKindResolver.resolveFileName(itemToken, CHUNK_NUMBER))
            .isEqualTo("faire-products-2026-12-02-$CHUNK_NUMBER.xlsx")
    }

    @Test
    fun `the directly downloaded bulk add products file is named by the request date alone`() {
        val requestedAt = DateTime(2026, 12, 2, 23, 0, DateTimeZone.UTC)

        assertThat(BulkProductExportChunkKindResolver.collectionBulkAddProductsFileName(requestedAt))
            .isEqualTo("faire-products-2026-12-02.xlsx")
    }
}
