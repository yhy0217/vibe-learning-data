package com.faire.catalogs.dormant_status_sync

import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.queries.ProductDormantStatusQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.dataimport.ImportedDataset
import com.faire.core.dataimport.ImportedDatasetRegistry
import com.faire.core.dataimport.ImportedEntityJobHandler
import com.faire.core.dataimport.ImportedEntityWriteEnforcerModule
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

private val EARLIER = DateTime(2026, 1, 1, 12, 0, 0, 500)

private val LATER = DateTime(2026, 1, 1, 12, 0, 0, 900)

private object ProductDormantStatusImportTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = WebConfig(port = 0),
                installJobPublisher = true,
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(EntitiesModule(DbCatalogProductDormantStatus::class))
        install(ImportedEntityWriteEnforcerModule)
        bindSet<ImportedDataset> {
            toInstance(ProductDormantStatusDatasets.UPSERT)
        }
        bindSet<ImportedDataset> {
            toInstance(ProductDormantStatusDatasets.DELETE)
        }
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}

/**
 * What is specific to this adopter: its two queue names, and that the payload the warehouse already
 * publishes lands on this entity's columns. Everything generic is covered by `core-data-import`.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductDormantStatusImportTest {
    @MiskTestModule
    private val module = ProductDormantStatusImportTestModule

    @Inject
    private lateinit var handler: ImportedEntityJobHandler

    @Inject
    private lateinit var registry: ImportedDatasetRegistry

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setUpClock() {
        clock.setNow(LATER.plusDays(1))
    }

    @Test
    fun `both dormant status queues resolve to their dataset under the names already published to`() {
        assertThat(registry.findByJobClass(ProductDormantStatusUpsertJob::class.java))
            .isEqualTo(ProductDormantStatusDatasets.UPSERT)
        assertThat(registry.findByJobClass(ProductDormantStatusDeleteJob::class.java))
            .isEqualTo(ProductDormantStatusDatasets.DELETE)
        assertThat(ProductDormantStatusDatasets.UPSERT.queueName)
            .isEqualTo("product-option-dormant-status-upsert")
        assertThat(ProductDormantStatusDatasets.DELETE.queueName)
            .isEqualTo("product-option-dormant-status-delete")
    }

    @Test
    fun `the payload the warehouse already publishes is consumed unchanged`() {
        val productToken = Token.generate<PRODUCT>()
        val upsertPayload = """
            {"records":[{"product_token":"${productToken.id}","is_dormant_eligible":true,"computed_at":"$EARLIER"}]}
        """.trimIndent()

        val jobRun = handler.handle(gson.fromJson(upsertPayload, ProductDormantStatusUpsertJob::class.java))

        assertThat(jobRun).isEqualTo(JobRun.done())
        val dormantStatus = checkNotNull(findDormantStatus(productToken))
        assertThat(dormantStatus.isDormantEligible).isTrue()
        assertThat(dormantStatus.computedAt).isEqualTo(EARLIER)
        assertThat(dormantStatus.importedAsOf).isEqualTo(EARLIER)
    }

    @Test
    fun `the delete payload the warehouse already publishes is consumed unchanged`() {
        val productToken = Token.generate<PRODUCT>()
        handler.handle(
            gson.fromJson(
                """{"records":[{"product_token":"${productToken.id}","is_dormant_eligible":true,"computed_at":"$EARLIER"}]}""",
                ProductDormantStatusUpsertJob::class.java,
            ),
        )
        val deletePayload = """{"records":[{"product_token":"${productToken.id}","computed_at":"$LATER"}]}"""

        val jobRun = handler.handle(gson.fromJson(deletePayload, ProductDormantStatusDeleteJob::class.java))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(findDormantStatus(productToken)).isNull()
    }

    private fun findDormantStatus(productToken: Token<PRODUCT>): DormantStatusSnapshot? =
        transactor.callPrimaryReadOnly { session ->
            ProductDormantStatusQueries.findByTokenOrNull(session, productToken)?.let {
                DormantStatusSnapshot(it.isDormantEligible, it.computedAt, it.importedAsOf)
            }
        }
}

private data class DormantStatusSnapshot(
    val isDormantEligible: Boolean,
    val computedAt: DateTime,
    val importedAsOf: DateTime?,
)
