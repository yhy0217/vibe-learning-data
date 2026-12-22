package com.faire.catalogs.product_change_history.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.persistence.queries.ProductChangeHistoryEntryQueries
import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor.PersistResult
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class CrdbProductChangeHistoryEntryPersistorTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(ProductChangeHistoryPersistenceModule)
        }
    }

    @Inject
    private lateinit var persistor: ProductChangeHistoryEntryPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `should return PERSISTED when saving new entry`() {
        val entry = createEnrichedEntry()

        val result = transactor.callPrimary { session ->
            persistor.persist(session, entry)
        }

        assertThat(result).isEqualTo(PersistResult.PERSISTED)
        transactor.callPrimaryReadOnly { session ->
            assertThat(loadEntry(session, entry).token)
                .isEqualTo(entry.token)
        }
    }

    @Test
    fun `should store every field of the entry`() {
        val entry = createEnrichedEntry().copy(
            changeApiPartnerToken = Token.generate<API_PARTNER>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = "Red / Large",
            inventoryLocationToken = Token.generate<INVENTORY_LOCATION>(),
            beforeValue = "\"Old Product\"",
        )

        transactor.callPrimary { session ->
            persistor.persist(session, entry)
        }

        transactor.callPrimaryReadOnly { session ->
            with(loadEntry(session, entry)) {
                assertThat(productToken).isEqualTo(entry.productToken)
                assertThat(entityTableName).isEqualTo(entry.entityTableName)
                assertThat(mdcOp).isEqualTo(entry.mdcOp)
                assertThat(mdcRop).isEqualTo(entry.mdcRop)
                assertThat(inventoryLocationToken).isEqualTo(entry.inventoryLocationToken)
                assertThat(toProductChangeHistoryEntryData(inventoryLocation = null)).isEqualTo(
                    ProductChangeHistoryEntryData(
                        versionId = entry.versionId,
                        fieldName = entry.fieldName,
                        fieldType = entry.fieldType,
                        entityIdentifier = entry.entityIdentifier,
                        beforeValue = entry.beforeValue,
                        afterValue = entry.afterValue,
                        changeOperation = entry.changeOperation,
                        productOptionToken = entry.productOptionToken,
                        productOptionName = entry.productOptionName,
                        changeSource = entry.changeSource,
                        changeUserToken = entry.changeUserToken,
                        changeApiPartnerToken = entry.changeApiPartnerToken,
                        changedAt = entry.changedAt,
                        inventoryLocation = null,
                    ),
                )
            }
        }
    }

    @Test
    fun `should truncate rop-derived fields that exceed the column length`() {
        val longValue = "com.faire.catalogs.products.backfill.CatalogsUndeleteProductsBackfill::53451"
        assertThat(longValue.length).isGreaterThan(64)
        val entry = createEnrichedEntry().copy(
            versionId = longValue,
            mdcOp = longValue,
            mdcRop = longValue,
        )

        val result = transactor.callPrimary { session ->
            persistor.persist(session, entry)
        }

        assertThat(result).isEqualTo(PersistResult.PERSISTED)
        transactor.callPrimaryReadOnly { session ->
            with(loadEntry(session, entry)) {
                assertThat(versionId).isEqualTo(longValue.take(64))
                assertThat(mdcOp).isEqualTo(longValue.take(64))
                assertThat(mdcRop).isEqualTo(longValue.take(64))
            }
        }
    }

    @Test
    fun `should return ALREADY_EXISTED when saving duplicate entry with same token`() {
        val entry = createEnrichedEntry()

        // First persist - should return PERSISTED
        val firstResult = transactor.callPrimary { session ->
            persistor.persist(session, entry)
        }
        assertThat(firstResult).isEqualTo(PersistResult.PERSISTED)

        // Second persist with same token - should return ALREADY_EXISTED and keep the first row
        val secondResult = transactor.callPrimary { session ->
            persistor.persist(session, entry.copy(afterValue = "\"Retried Product\""))
        }
        assertThat(secondResult).isEqualTo(PersistResult.ALREADY_EXISTED)

        transactor.callPrimaryReadOnly { session ->
            assertThat(loadEntry(session, entry).afterValue)
                .isEqualTo(entry.afterValue)
        }
    }

    private fun loadEntry(session: ReadSession, entry: EnrichedProductChangeHistoryEntry): DbProductChangeHistoryEntry {
        return checkNotNull(
            ProductChangeHistoryEntryQueries.findByProductTokenAndTokenOrNull(session, entry.productToken, entry.token),
        )
    }

    private fun createEnrichedEntry(
        token: Token<PRODUCT_CHANGE_HISTORY_ENTRY> = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
    ): EnrichedProductChangeHistoryEntry {
        return EnrichedProductChangeHistoryEntry(
            token = token,
            productToken = Token.generate<PRODUCT>(),
            versionId = "version-123",
            changedAt = clock.currentDateTime(),
            entityTableName = "products",
            entityIdentifier = "123",
            changeOperation = ChangeOperation.ADDED,
            changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            changeUserToken = Token.generate<USER>(),
            changeApiPartnerToken = null,
            productOptionToken = null,
            productOptionName = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            beforeValue = null,
            afterValue = "\"New Product\"",
            mdcOp = "op-123",
            mdcRop = "pop-456",
            inventoryLocationToken = null,
        )
    }
}
