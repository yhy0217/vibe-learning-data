package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val OVERVIEW_EVENTS by ServiceEventFixture.eventIdentifier<String, BulkProductImportRunOverviewMigratingEvent>()

private const val PRODUCTS_CREATED_COUNT = 1L
private const val PRODUCTS_DRAFT_CREATED_COUNT = 2L
private const val PRODUCTS_UPDATED_COUNT = 3L
private const val PRODUCTS_UNCHANGED_COUNT = 4L
private const val PRODUCTS_WITH_ERRORS_COUNT = 5L
private const val PRODUCTS_DELETED_COUNT = 6L
private const val PRODUCTS_WITH_WARNINGS_COUNT = 7L
private const val PRODUCTS_WITH_QUALITY_ISSUES_COUNT = 8L

private object BulkProductImportRunOverviewEventConsumerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportRunOverviewEventConsumerTest {
    @MiskTestModule
    private val module = BulkProductImportRunOverviewEventConsumerTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var runFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `an event creates the overview with the monolith id, every count and the replicated run`() {
        val runToken = createRun()
        val id = Id.generate<DbCatalogsBulkProductImportRunOverview>()
        val createdAtMillis = clock.currentDateTime().minusDays(1).withMillisOfSecond(0).millis

        publish(buildEvent(id, runToken, createdAtMillis))

        transactor.callPrimaryReadOnly { session ->
            with(checkNotNull(session.get(DbCatalogsBulkProductImportRunOverview::class, id))) {
                assertThat(bulkProductImportRun.token).isEqualTo(runToken)
                assertThat(productsCreatedCount).isEqualTo(PRODUCTS_CREATED_COUNT)
                assertThat(productsDraftCreatedCount).isEqualTo(PRODUCTS_DRAFT_CREATED_COUNT)
                assertThat(productsUpdatedCount).isEqualTo(PRODUCTS_UPDATED_COUNT)
                assertThat(productsUnchangedCount).isEqualTo(PRODUCTS_UNCHANGED_COUNT)
                assertThat(productsWithErrorsCount).isEqualTo(PRODUCTS_WITH_ERRORS_COUNT)
                assertThat(productsDeletedCount).isEqualTo(PRODUCTS_DELETED_COUNT)
                assertThat(productsWithWarningsCount).isEqualTo(PRODUCTS_WITH_WARNINGS_COUNT)
                assertThat(productsWithQualityIssuesCount).isEqualTo(PRODUCTS_WITH_QUALITY_ISSUES_COUNT)
                assertThat(fileIsInvalid).isTrue()
                assertThat(createdAt.millis).isEqualTo(createdAtMillis)
            }
        }
    }

    @Test
    fun `a newer event overwrites the stored overview and carries its deleted flag`() {
        val runToken = createRun()
        val id = Id.generate<DbCatalogsBulkProductImportRunOverview>()
        val event = buildEvent(id, runToken, clock.currentTimeMillis())

        publish(event)
        publish(event.copy(version = 1, deleted = true))
        transactor.callPrimaryReadOnly { session ->
            val overview = checkNotNull(session.get(DbCatalogsBulkProductImportRunOverview::class, id))
            assertThat(overview.deleted).isTrue()
            assertThat(overview.sourceVersion).isEqualTo(1)
        }

        publish(event.copy(version = 2, productsCreatedCount = PRODUCTS_CREATED_COUNT + 1))
        transactor.callPrimaryReadOnly { session ->
            val overview = checkNotNull(session.get(DbCatalogsBulkProductImportRunOverview::class, id))
            assertThat(overview.deleted).isFalse()
            assertThat(overview.productsCreatedCount).isEqualTo(PRODUCTS_CREATED_COUNT + 1)
        }
    }

    @Test
    fun `an older event than the stored overview is ignored`() {
        val runToken = createRun()
        val id = Id.generate<DbCatalogsBulkProductImportRunOverview>()
        val event = buildEvent(id, runToken, clock.currentTimeMillis()).copy(version = 2, deleted = true)

        publish(event)
        publish(event.copy(version = 1, deleted = false))

        transactor.callPrimaryReadOnly { session ->
            val overview = checkNotNull(session.get(DbCatalogsBulkProductImportRunOverview::class, id))
            assertThat(overview.deleted).isTrue()
            assertThat(overview.sourceVersion).isEqualTo(2)
        }
    }

    @Test
    fun `an event whose run has not been replicated yet fails without writing an overview`() {
        val id = Id.generate<DbCatalogsBulkProductImportRunOverview>()

        assertThatThrownBy { publish(buildEvent(id, Token.generate(), clock.currentTimeMillis())) }
            .hasStackTraceContaining("must be replicated before its overview")

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.get(DbCatalogsBulkProductImportRunOverview::class, id)).isNull()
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

    private fun publish(event: BulkProductImportRunOverviewMigratingEvent) {
        serviceEventFixture.createEvent(OVERVIEW_EVENTS, event.id) { event }
    }

    private fun buildEvent(
        id: Id<DbCatalogsBulkProductImportRunOverview>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        createdAtMillis: Long,
    ): BulkProductImportRunOverviewMigratingEvent {
        return BulkProductImportRunOverviewMigratingEvent(
            id = id.longValue().toString(),
            bulkProductImportRunToken = runToken,
            productsCreatedCount = PRODUCTS_CREATED_COUNT,
            productsDraftCreatedCount = PRODUCTS_DRAFT_CREATED_COUNT,
            productsUpdatedCount = PRODUCTS_UPDATED_COUNT,
            productsUnchangedCount = PRODUCTS_UNCHANGED_COUNT,
            productsWithErrorsCount = PRODUCTS_WITH_ERRORS_COUNT,
            productsDeletedCount = PRODUCTS_DELETED_COUNT,
            productsWithWarningsCount = PRODUCTS_WITH_WARNINGS_COUNT,
            productsWithQualityIssuesCount = PRODUCTS_WITH_QUALITY_ISSUES_COUNT,
            fileIsInvalid = true,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = createdAtMillis,
        )
    }
}
