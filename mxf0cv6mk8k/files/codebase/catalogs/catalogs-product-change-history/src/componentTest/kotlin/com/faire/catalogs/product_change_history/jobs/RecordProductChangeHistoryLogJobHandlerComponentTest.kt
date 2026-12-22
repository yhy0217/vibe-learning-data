package com.faire.catalogs.product_change_history.jobs

import com.faire.catalogs.CatalogsDatabaseModule
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.persistence.queries.ProductChangeHistoryEntryQueries
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryRecordingModule
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.Id
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation.ADDED
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

// The job handler validates `entityName` against the set of registered database entities, so
// this test uses the module's own real table instead of the test-only entities whose CRDB schema
// migration lives under `src/integrationTest/resources` and only applies when the Misk service
// lifecycle starts.
private const val ENTITY_TABLE_NAME = "product_change_history_entries"

private object RecordProductChangeHistoryLogJobHandlerComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = WebConfig(port = 0),
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(CatalogsDatabaseModule)
        install(ProductChangeHistoryPersistenceModule)
        install(ProductChangeHistoryRecordingModule)
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@MiskTest(startService = false)
internal class RecordProductChangeHistoryLogJobHandlerComponentTest {
    @MiskTestModule
    private val module = RecordProductChangeHistoryLogJobHandlerComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobHandler: RecordProductChangeHistoryLogJobHandler

    @Inject
    private lateinit var clock: TestClock

    private val productToken: Token<TokenType.PRODUCT> = Token.generate()

    @Test
    fun `should successfully record product change history entry`() {
        val job = recordProductChangeHistoryLogJob(oldValue = null, newValue = "New Tracked Name")

        val jobRun = jobHandler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val dbEntry = transactor.callPrimaryReadOnly { session ->
            ProductChangeHistoryEntryQueries.findByProductTokenAndTokenOrNull(session, productToken, job.token)
        }!!
        with(dbEntry) {
            assertThat(productToken).isEqualTo(job.productToken)
            assertThat(productOptionToken).isNull()
            assertThat(entityTableName).isEqualTo(ENTITY_TABLE_NAME)
            assertThat(fieldName).isEqualTo("column_name")
            assertThat(fieldType).isEqualTo(LIFECYCLE_STATE)
            assertThat(changeOperation).isEqualTo(ADDED)
            assertThat(beforeValue).isNull()
            assertThat(afterValue).isEqualTo("\"New Tracked Name\"")
        }
    }

    @Test
    fun `should skip job execution if the job has no product token`() {
        val job = recordProductChangeHistoryLogJob(
            oldValue = null,
            newValue = "New Tracked Name",
            productToken = null,
        )

        val jobRun = jobHandler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product change history job has no product token")
    }

    @Test
    fun `should skip job execution if a validation error occurs`() {
        val job = recordProductChangeHistoryLogJob(oldValue = "INVALID OLD VALUE", newValue = "New value")

        val jobRun = jobHandler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product change history validation failed")
    }

    private fun recordProductChangeHistoryLogJob(
        oldValue: String?,
        newValue: String?,
        productToken: Token<TokenType.PRODUCT>? = this.productToken,
    ): RecordProductChangeHistoryLogJob = RecordProductChangeHistoryLogJob(
        token = Token.generate(),
        entityName = ENTITY_TABLE_NAME,
        entityId = Id.generate<DbProductChangeHistoryEntry>(),
        columnName = "column_name",
        fieldType = LIFECYCLE_STATE,
        oldValue = oldValue,
        newValue = newValue,
        changedAt = clock.currentTimeMillis(),
        changeType = ADDED,
        changeSource = ProductCreationSource(createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT),
        mdcOp = "TEST_OP",
        mdcRop = "TEST_ROP",
        productToken = productToken,
    )
}
