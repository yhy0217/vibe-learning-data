package com.faire.catalogs.product_change_history.jobs

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.DbTestProductAndOptionReferenceEntity
import com.faire.catalogs.product_change_history.TestProductChangeHistoryEntitiesModule
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.persistence.queries.ProductChangeHistoryEntryQueries
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryRecordingModule
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@MiskTest(startService = true)
internal class RecordProductChangeHistoryLogJobHandlerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(ProductChangeHistoryPersistenceModule)
            install(ProductChangeHistoryRecordingModule)
            install(TestProductChangeHistoryEntitiesModule)
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobHandler: RecordProductChangeHistoryLogJobHandler

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var productToken: Token<TokenType.PRODUCT>

    @BeforeEach
    fun setup() {
        val brand = brandBuilderProvider.get().build()

        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `records entry without an option name when the product option no longer exists`() {
        val job = RecordProductChangeHistoryLogJob(
            token = Token.generate<TokenType.PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityName = "test_product_and_option_reference_entities",
            entityId = Id.generate<DbTestProductAndOptionReferenceEntity>(),
            columnName = "column_name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "New Tracked Name",
            changedAt = clock.currentTimeMillis(),
            changeType = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = ProductCreationSource(createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT),
            mdcOp = "TEST_OP",
            mdcRop = "TEST_ROP",
            productToken = productToken,
            productOptionToken = Token.generate<TokenType.PRODUCT_OPTION>(),
        )

        val jobRun = jobHandler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val dbEntry = transactor.callPrimaryReadOnly { session ->
            ProductChangeHistoryEntryQueries.findByProductTokenAndTokenOrNull(session, productToken, job.token)
        }!!
        with(dbEntry) {
            assertThat(productOptionToken).isEqualTo(job.productOptionToken)
            assertThat(productOptionName).isNull()
        }
    }
}
