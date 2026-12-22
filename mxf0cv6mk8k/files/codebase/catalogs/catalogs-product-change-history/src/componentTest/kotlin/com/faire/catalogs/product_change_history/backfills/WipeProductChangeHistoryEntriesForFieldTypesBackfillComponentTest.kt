package com.faire.catalogs.product_change_history.backfills

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.CatalogsDatabaseModule
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.product_change_history.backfill.WipeProductChangeHistoryEntriesForFieldTypesBackfill
import com.faire.catalogs.product_change_history.backfill.WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntryTable
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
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
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object WipeProductChangeHistoryEntriesForFieldTypesBackfillComponentTestModule : KAbstractModule() {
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
        install(FakeFaireBackfilaModule)
        install(BackfillModule.create<WipeProductChangeHistoryEntriesForFieldTypesBackfill>())
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class WipeProductChangeHistoryEntriesForFieldTypesBackfillComponentTest {
    @MiskTestModule
    private val module = WipeProductChangeHistoryEntriesForFieldTypesBackfillComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var backfila: Backfila

    @Test
    fun `dry run does not delete any entries`() {
        val entry1Token = createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        val entry2Token = createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        runWipe(Parameters(FieldType.LIFECYCLE_STATE), dryRun = true)

        assertThat(remainingEntryTokens()).containsExactlyInAnyOrder(entry1Token, entry2Token)
    }

    @Test
    fun `wet run deletes all entries of specified type`() {
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        runWipe(Parameters(FieldType.LIFECYCLE_STATE))

        assertThat(remainingEntryTokens()).isEmpty()
    }

    @Test
    fun `backfill handles empty table`() {
        assertThat(remainingEntryTokens()).isEmpty()

        runWipe(Parameters(FieldType.LIFECYCLE_STATE))

        assertThat(remainingEntryTokens()).isEmpty()
    }

    @Test
    fun `filters by single field type`() {
        createTestEntry(fieldType = FieldType.WHOLESALE_PRICE)
        val retailPriceToken = createTestEntry(fieldType = FieldType.RETAIL_PRICE)
        val lifecycleStateToken = createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        runWipe(Parameters(FieldType.WHOLESALE_PRICE))

        assertThat(remainingEntryTokens()).containsExactlyInAnyOrder(retailPriceToken, lifecycleStateToken)
    }

    @Test
    fun `filters by multiple field types`() {
        createTestEntry(fieldType = FieldType.WHOLESALE_PRICE)
        createTestEntry(fieldType = FieldType.RETAIL_PRICE)
        val lifecycleStateToken = createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        val inventoryToken = createTestEntry(fieldType = FieldType.ON_HAND_INVENTORY)

        runWipe(Parameters(FieldType.WHOLESALE_PRICE, FieldType.RETAIL_PRICE))

        assertThat(remainingEntryTokens()).containsExactlyInAnyOrder(lifecycleStateToken, inventoryToken)
    }

    @Test
    fun `filters by changedAtBefore date`() {
        val cutoffDate = clock.currentDateTime()

        clock.setNow(cutoffDate.minusDays(5))
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        clock.setNow(cutoffDate.plusDays(5))
        val recentToken1 = createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        val recentToken2 = createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        runWipe(Parameters(arrayOf(FieldType.LIFECYCLE_STATE), cutoffDate))

        assertThat(remainingEntryTokens()).containsExactlyInAnyOrder(recentToken1, recentToken2)
    }

    @Test
    fun `filters by both field type and changedAtBefore date`() {
        val cutoffDate = clock.currentDateTime()

        clock.setNow(cutoffDate.minusDays(5))
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)
        val oldWholesalePriceToken = createTestEntry(fieldType = FieldType.WHOLESALE_PRICE)

        clock.setNow(cutoffDate.plusDays(5))
        val recentLifecycleToken = createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        runWipe(Parameters(arrayOf(FieldType.LIFECYCLE_STATE), cutoffDate))

        assertThat(remainingEntryTokens()).containsExactlyInAnyOrder(
            oldWholesalePriceToken,
            recentLifecycleToken,
        )
    }

    @Test
    fun `no date filter deletes all entries of specified type`() {
        val cutoffDate = clock.currentDateTime()

        clock.setNow(cutoffDate.minusDays(10))
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        clock.setNow(cutoffDate)
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        clock.setNow(cutoffDate.plusDays(10))
        createTestEntry(fieldType = FieldType.LIFECYCLE_STATE)

        val otherToken = createTestEntry(fieldType = FieldType.WHOLESALE_PRICE)

        runWipe(Parameters(arrayOf(FieldType.LIFECYCLE_STATE), null))

        assertThat(remainingEntryTokens()).containsExactly(otherToken)
    }

    /**
     * The backfill pages over distinct product tokens. One product per batch checks that no product's entries are
     * skipped or left behind at a batch boundary.
     */
    @Test
    fun `deletes matching entries of every product when each batch holds one product`() {
        val keptTokens = List(3) { Token.generate<PRODUCT>() }.map { productToken ->
            createTestEntry(fieldType = FieldType.LIFECYCLE_STATE, productToken = productToken)
            createTestEntry(fieldType = FieldType.LIFECYCLE_STATE, productToken = productToken)
            createTestEntry(fieldType = FieldType.WHOLESALE_PRICE, productToken = productToken)
        }

        runWipe(Parameters(FieldType.LIFECYCLE_STATE), pageSize = 1)

        assertThat(remainingEntryTokens()).containsExactlyInAnyOrderElementsOf(keptTokens)
    }

    /**
     * Each delete statement removes at most 1000 rows, so this checks that runBatch repeats until nothing is left.
     */
    @Test
    fun `deletes every matching entry when a batch has more entries than one delete chunk`() {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            repeat(1_001) {
                saveTestEntry(session, productToken, FieldType.LIFECYCLE_STATE)
            }
        }
        val keptToken = createTestEntry(fieldType = FieldType.WHOLESALE_PRICE, productToken = productToken)

        runWipe(Parameters(FieldType.LIFECYCLE_STATE))

        assertThat(remainingEntryTokens()).containsExactly(keptToken)
    }

    private fun runWipe(parameters: Parameters, dryRun: Boolean = false, pageSize: Int? = null) {
        backfila.runBackfill<WipeProductChangeHistoryEntriesForFieldTypesBackfill, Parameters>(
            params = parameters,
            dryRun = dryRun,
            pageSize = pageSize,
        )
    }

    private fun createTestEntry(
        fieldType: FieldType,
        productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
    ): Token<PRODUCT_CHANGE_HISTORY_ENTRY> {
        return transactor.callPrimary { session -> saveTestEntry(session, productToken, fieldType).token }
    }

    private fun saveTestEntry(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        fieldType: FieldType,
    ): DbProductChangeHistoryEntry {
        val entry = DbProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            productToken = productToken,
            versionId = "version_${clock.currentTimeMillis()}",
            changedAt = clock.currentDateTime(),
            entityTableName = "DbCatalogProduct",
            entityIdentifier = productToken.id,
            changeOperation = ChangeOperation.MODIFIED,
            changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            changeUserToken = null,
            changeApiPartnerToken = null,
            productOptionToken = null,
            productOptionName = null,
            fieldName = "lifecycleState",
            fieldType = fieldType,
            beforeValue = null,
            afterValue = "Updated Value",
            mdc = "MDC_OP",
            mdcRop = "MDC_ROP",
        )
        session.save(entry)
        return entry
    }

    private fun remainingEntryTokens(): List<Token<PRODUCT_CHANGE_HISTORY_ENTRY>> {
        return transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                session.createYawnCriteria(DbProductChangeHistoryEntryTable).list().map { it.token }
            }
        }
    }
}
