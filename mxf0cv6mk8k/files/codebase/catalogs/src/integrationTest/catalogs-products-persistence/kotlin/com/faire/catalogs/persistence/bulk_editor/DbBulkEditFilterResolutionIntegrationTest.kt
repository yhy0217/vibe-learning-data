package com.faire.catalogs.persistence.bulk_editor

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditFilterResolution
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditFilterResolution.ResolutionStatus
import com.faire.catalogs.persistence.bulk_editor.queries.BulkEditFilterResolutionQueries
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductsFilterRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class DbBulkEditFilterResolutionIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbBulkEditFilterResolution.Factory

    @Test
    fun `factory persists row in RESOLVING with all required fields`() {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        val brandToken = Token.generate<BRAND>()
        val filtersBytes = BrandProductsFilterRequest(query = "summer-2025").encode()
        val sourceBytes = ProductCreationSource(
            createdWith = Product.CreatedWith.BULK_PRODUCT_EDITOR,
        ).encode()

        val saved = transactor.callPrimary { session ->
            factory.create(
                session = session,
                batchOperationToken = batchOperationToken,
                brandToken = brandToken,
                filters = filtersBytes,
                productCreationSource = sourceBytes,
            )
        }

        assertThat(saved.batchOperationToken).isEqualTo(batchOperationToken)
        assertThat(saved.brandToken).isEqualTo(brandToken)
        assertThat(saved.resolutionStatus).isEqualTo(ResolutionStatus.RESOLVING)
        assertThat(saved.lastEnqueuedProductToken).isNull()
        assertThat(saved.filters).isEqualTo(filtersBytes)
        assertThat(saved.productCreationSource).isEqualTo(sourceBytes)
        assertThat(saved.createdAt).isNotNull()
        assertThat(saved.updatedAt).isNotNull()

        val loaded = transactor.callPrimaryReadOnly { session ->
            BulkEditFilterResolutionQueries.findByBatchOperationToken(session, batchOperationToken)
        }!!
        assertThat(loaded.resolutionStatus).isEqualTo(ResolutionStatus.RESOLVING)
        assertThat(loaded.brandToken).isEqualTo(brandToken)
        assertThat(loaded.filters).isEqualTo(filtersBytes)
        assertThat(loaded.productCreationSource).isEqualTo(sourceBytes)
        assertThat(BrandProductsFilterRequest.ADAPTER.decode(loaded.filters).query).isEqualTo("summer-2025")
        assertThat(ProductCreationSource.ADAPTER.decode(loaded.productCreationSource).createdWith)
            .isEqualTo(Product.CreatedWith.BULK_PRODUCT_EDITOR)
    }

    @Test
    fun `state machine transitions through RESOLVING to PROCESSING to COMPLETED`() {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        val cursor = Token.generate<PRODUCT>()
        createSeed(batchOperationToken)

        transactor.callPrimary { session ->
            val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, batchOperationToken)!!
            row.startProcessing()
            row.checkpointLastEnqueuedProductToken(cursor)
            session.update(row)
        }

        transactor.callPrimaryReadOnly { session ->
            val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, batchOperationToken)!!
            assertThat(row.resolutionStatus).isEqualTo(ResolutionStatus.PROCESSING)
            assertThat(row.lastEnqueuedProductToken).isEqualTo(cursor)
            assertThat(row.version).isGreaterThan(0L)
        }

        transactor.callPrimary { session ->
            val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, batchOperationToken)!!
            row.complete()
            session.update(row)
        }

        transactor.callPrimaryReadOnly { session ->
            val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, batchOperationToken)!!
            assertThat(row.resolutionStatus).isEqualTo(ResolutionStatus.COMPLETED)
        }
    }

    @Test
    fun `markResolutionFailed allowed from RESOLVING and from PROCESSING`() {
        val tokenFromResolving = Token.generate<BATCH_OPERATION>()
        createSeed(tokenFromResolving)
        transactor.callPrimary { session ->
            val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, tokenFromResolving)!!
            row.markResolutionFailed()
            session.update(row)
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(BulkEditFilterResolutionQueries.findByBatchOperationToken(session, tokenFromResolving)!!.resolutionStatus)
                .isEqualTo(ResolutionStatus.RESOLUTION_FAILED)
        }

        val tokenFromProcessing = Token.generate<BATCH_OPERATION>()
        createSeed(tokenFromProcessing)
        transactor.callPrimary { session ->
            val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, tokenFromProcessing)!!
            row.startProcessing()
            row.markResolutionFailed()
            session.update(row)
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(BulkEditFilterResolutionQueries.findByBatchOperationToken(session, tokenFromProcessing)!!.resolutionStatus)
                .isEqualTo(ResolutionStatus.RESOLUTION_FAILED)
        }
    }

    @Test
    fun `complete from RESOLVING throws because PROCESSING is required`() {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        createSeed(batchOperationToken)

        assertThatThrownBy {
            transactor.callPrimary { session ->
                val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, batchOperationToken)!!
                row.complete()
            }
        }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `checkpointLastEnqueuedProductToken from RESOLVING throws because PROCESSING is required`() {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        createSeed(batchOperationToken)

        assertThatThrownBy {
            transactor.callPrimary { session ->
                val row = BulkEditFilterResolutionQueries.findByBatchOperationToken(session, batchOperationToken)!!
                row.checkpointLastEnqueuedProductToken(Token.generate())
            }
        }.isInstanceOf(IllegalStateException::class.java)
    }

    private fun createSeed(batchOperationToken: Token<BATCH_OPERATION>): DbBulkEditFilterResolution {
        return transactor.callPrimary { session ->
            factory.create(
                session = session,
                batchOperationToken = batchOperationToken,
                brandToken = Token.generate(),
                filters = BrandProductsFilterRequest().encode(),
                productCreationSource = ProductCreationSource(
                    createdWith = Product.CreatedWith.BULK_PRODUCT_EDITOR,
                ).encode(),
            )
        }
    }
}
