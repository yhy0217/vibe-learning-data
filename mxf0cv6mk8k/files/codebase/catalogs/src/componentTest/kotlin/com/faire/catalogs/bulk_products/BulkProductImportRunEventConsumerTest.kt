package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.Mode
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val UPLOADED_IMAGE_COUNT = 3L
private const val UPDATED_UPLOADED_IMAGE_COUNT = 5L
private const val HIGH_VERSION = 5L
private const val LOW_VERSION = 3L
private const val BATCH_LOWER_VERSION = 1L
private const val BATCH_HIGHER_VERSION = 2L

private object BulkProductImportRunEventConsumerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportRunEventConsumerTest {
    @MiskTestModule
    private val module = BulkProductImportRunEventConsumerTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `new event creates a run with every field from the event`() {
        val createdAtMillis = serviceEventFixture.clock.currentDateTime().minusDays(1).withMillisOfSecond(0).millis
        val event = serviceEventFixture.createBulkProductImportRun(
            mode = Mode.DRY_RUN,
            batchOperationToken = Token.generate(),
            productsToProcessCount = 10,
            brandCatalogUpdateRequisitionToken = Token.generate(),
            documentToken = Token.generate(),
            createdAtMillis = createdAtMillis,
            uploadedImageCount = UPLOADED_IMAGE_COUNT,
        )

        val run = transactor.callPrimaryReadOnly { session -> findRun(session, event.token) }

        with(run) {
            assertThat(sourceVersion).isEqualTo(event.version)
            assertThat(token).isEqualTo(event.token)
            assertThat(brandToken).isEqualTo(event.brandToken)
            assertThat(documentId).isEqualTo(event.documentId)
            assertThat(userToken).isEqualTo(event.userToken)
            assertThat(batchOperationToken).isEqualTo(event.batchOperationToken)
            assertThat(status).isEqualTo(event.status)
            assertThat(type).isEqualTo(event.type)
            assertThat(mode).isEqualTo(event.mode)
            assertThat(uploadedImageCount).isEqualTo(event.uploadedImageCount)
            assertThat(productsToProcessCount).isEqualTo(event.productsToProcessCount)
            assertThat(linesheetType).isEqualTo(event.linesheetType)
            assertThat(brandCatalogUpdateRequisitionToken).isEqualTo(event.brandCatalogUpdateRequisitionToken)
            assertThat(documentToken).isEqualTo(event.documentToken)
            assertThat(createdAt.millis).isEqualTo(event.createdAtMillis)
        }
    }

    @Test
    fun `update with a higher version changes the run and updates sourceVersion`() {
        val event = serviceEventFixture.createBulkProductImportRun()

        val updatedEvent = serviceEventFixture.updateBulkProductImportRun(event.token) {
            it.copy(status = ImportStatus.COMPLETE, uploadedImageCount = UPDATED_UPLOADED_IMAGE_COUNT)
        }

        val run = transactor.callPrimaryReadOnly { session -> findRun(session, event.token) }

        assertThat(run.status).isEqualTo(ImportStatus.COMPLETE)
        assertThat(run.uploadedImageCount).isEqualTo(UPDATED_UPLOADED_IMAGE_COUNT)
        assertThat(run.sourceVersion).isEqualTo(updatedEvent.version)
    }

    @Test
    fun `event with a lower version than sourceVersion is ignored`() {
        val event = serviceEventFixture.createBulkProductImportRun(version = HIGH_VERSION)

        serviceEventFixture.updateBulkProductImportRun(event.token) {
            it.copy(version = LOW_VERSION, status = ImportStatus.COMPLETE)
        }

        val run = transactor.callPrimaryReadOnly { session -> findRun(session, event.token) }

        assertThat(run.status).isEqualTo(ImportStatus.PENDING)
        assertThat(run.sourceVersion).isEqualTo(HIGH_VERSION)
    }

    @Test
    fun `a batch with two versions of the same run applies only the higher version`() {
        val events = serviceEventFixture.createBulkProductImportRunBatch(
            eventModifiers = listOf(
                { event -> event.copy(version = BATCH_LOWER_VERSION, status = ImportStatus.PENDING) },
                { event -> event.copy(version = BATCH_HIGHER_VERSION, status = ImportStatus.COMPLETE) },
            ),
        )
        val token = events.first().token

        val run = transactor.callPrimaryReadOnly { session -> findRun(session, token) }

        assertThat(run.status).isEqualTo(ImportStatus.COMPLETE)
        assertThat(run.sourceVersion).isEqualTo(BATCH_HIGHER_VERSION)
    }

    private fun findRun(session: ReadSession, token: Token<BULK_PRODUCT_IMPORT_RUN>): DbCatalogsBulkProductImportRun {
        return CatalogsBulkProductImportRunQueries.findByTokenOrNull(session, token)!!
    }
}
