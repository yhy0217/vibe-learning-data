package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val LOG_EVENTS by ServiceEventFixture.eventIdentifier<String, BulkProductImportRunLogMigratingEvent>()

private const val ROW_NUMBER = 12
private const val PAGE_SIZE = 10

private object BulkProductImportRunLogEventConsumerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportRunLogEventConsumerTest {
    @MiskTestModule
    private val module = BulkProductImportRunLogEventConsumerTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var runFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `an event creates the log with the monolith id, every field and the replicated run`() {
        val runToken = createRun()
        val id = Id.generate<DbCatalogsBulkProductImportRunLog>()
        val createdAtMillis = clock.currentDateTime().minusDays(1).withMillisOfSecond(0).millis
        val event = buildEvent(id, runToken, createdAtMillis)

        publish(event)

        transactor.callPrimaryReadOnly { session ->
            with(checkNotNull(session.get(DbCatalogsBulkProductImportRunLog::class, id))) {
                assertThat(token).isEqualTo(event.token)
                assertThat(bulkProductImportRun.token).isEqualTo(runToken)
                assertThat(status).isEqualTo(ImportStatus.ERROR_INVALID_ROW)
                assertThat(rowNumber).isEqualTo(ROW_NUMBER)
                assertThat(rowKey).isEqualTo("row-key")
                assertThat(rootEntityToken).isEqualTo("p_root")
                assertThat(rootEntityAction).isEqualTo(EntityAction.ENTITY_UPDATED)
                assertThat(statusMessage).isEqualTo("Le prix est requis")
                assertThat(englishStatusMessage).isEqualTo("Price is required")
                assertThat(errorColumnIdentifier).isEqualTo("price")
                assertThat(errorCode).isEqualTo(BulkProductImportIssue.Code.FILE_UNREADABLE)
                assertThat(draftOrigin).isEqualTo(DraftOrigin.REQUESTED)
                assertThat(createdAt.millis).isEqualTo(createdAtMillis)
            }
        }
    }

    @Test
    fun `a newer event marks the stored log deleted`() {
        val runToken = createRun()
        val id = Id.generate<DbCatalogsBulkProductImportRunLog>()
        val event = buildEvent(id, runToken, clock.currentTimeMillis())

        publish(event)
        publish(event.copy(version = 1, deleted = true))

        transactor.callPrimaryReadOnly { session ->
            val log = checkNotNull(session.get(DbCatalogsBulkProductImportRunLog::class, id))
            assertThat(log.deleted).isTrue()
            assertThat(log.sourceVersion).isEqualTo(1)
            assertThat(
                CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                    session = session,
                    importRunId = log.bulkProductImportRun.id,
                    limit = PAGE_SIZE,
                    lastRowNum = null,
                    lastId = null,
                    fileLevelNotesAtRunLevel = false,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `an older event than the stored log is ignored`() {
        val runToken = createRun()
        val id = Id.generate<DbCatalogsBulkProductImportRunLog>()
        val event = buildEvent(id, runToken, clock.currentTimeMillis()).copy(version = 2, deleted = true)

        publish(event)
        publish(event.copy(version = 1, deleted = false))

        transactor.callPrimaryReadOnly { session ->
            val log = checkNotNull(session.get(DbCatalogsBulkProductImportRunLog::class, id))
            assertThat(log.deleted).isTrue()
            assertThat(log.sourceVersion).isEqualTo(2)
        }
    }

    @Test
    fun `an event whose run has not been replicated yet fails without writing a log`() {
        val id = Id.generate<DbCatalogsBulkProductImportRunLog>()

        assertThatThrownBy { publish(buildEvent(id, Token.generate(), clock.currentTimeMillis())) }
            .hasStackTraceContaining("must be replicated before its log")

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.get(DbCatalogsBulkProductImportRunLog::class, id)).isNull()
        }
    }

    private fun createRun(): Token<BULK_PRODUCT_IMPORT_RUN> {
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        transactor.callPrimary { session ->
            runFactory.create(
                session = session,
                token = runToken,
                brandToken = Token.generate(),
                documentId = "document-id",
                userToken = Token.generate(),
                type = ImportType.BULK_UPLOADER,
            )
        }
        return runToken
    }

    private fun publish(event: BulkProductImportRunLogMigratingEvent) {
        serviceEventFixture.createEvent(LOG_EVENTS, event.id) { event }
    }

    private fun buildEvent(
        id: Id<DbCatalogsBulkProductImportRunLog>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        createdAtMillis: Long,
    ): BulkProductImportRunLogMigratingEvent {
        return BulkProductImportRunLogMigratingEvent(
            id = id.longValue().toString(),
            token = Token.generate(),
            bulkProductImportRunToken = runToken,
            rootEntityToken = "p_root",
            rootEntityAction = EntityAction.ENTITY_UPDATED,
            rowNumber = ROW_NUMBER,
            rowKey = "row-key",
            status = ImportStatus.ERROR_INVALID_ROW,
            statusMessage = "Le prix est requis",
            englishStatusMessage = "Price is required",
            errorColumnIdentifier = "price",
            errorCode = BulkProductImportIssue.Code.FILE_UNREADABLE,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = createdAtMillis,
            draftOrigin = DraftOrigin.REQUESTED,
        )
    }
}
