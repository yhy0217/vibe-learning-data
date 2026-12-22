package com.faire.catalogs.product_change_history.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.persistence.queries.ProductChangeHistoryEntryQueries
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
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
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class DbProductChangeHistoryEntryTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(ProductChangeHistoryPersistenceModule)
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `entity can be persisted and loaded - required fields only`() {
        val productToken = Token.generate<PRODUCT>()
        val versionId = "version123"
        val changedAt = clock.currentDateTime()
        val entityName = "DbCatalogProduct"
        val entityIdentifier = productToken.id
        val changeOperation = ChangeOperation.ADDED
        val changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
        val fieldName = "name"
        val fieldType = FieldType.LIFECYCLE_STATE
        val afterValue = "My Test Product"

        val entry = transactor.callPrimary { session ->
            createChangeHistoryEntry(
                session = session,
                productToken = productToken,
                versionId = versionId,
                changedAt = changedAt,
                entityName = entityName,
                entityIdentifier = entityIdentifier,
                changeOperation = changeOperation,
                changeSource = changeSource,
                fieldName = fieldName,
                fieldType = fieldType,
                afterValue = afterValue,
            )
        }

        transactor.callPrimary { session ->
            val dbEntry = loadEntry(session, entry)

            assertThat(dbEntry.token).isEqualTo(entry.token)
            assertThat(dbEntry.productToken).isEqualTo(productToken)
            assertThat(dbEntry.versionId).isEqualTo(versionId)
            assertThat(dbEntry.changedAt).isEqualTo(changedAt)
            assertThat(dbEntry.entityTableName).isEqualTo(entityName)
            assertThat(dbEntry.entityIdentifier).isEqualTo(entityIdentifier)
            assertThat(dbEntry.changeOperation).isEqualTo(changeOperation)
            assertThat(dbEntry.changeSource).isEqualTo(changeSource)
            assertThat(dbEntry.changeUserToken).isNull()
            assertThat(dbEntry.changeApiPartnerToken).isNull()
            assertThat(dbEntry.productOptionToken).isNull()
            assertThat(dbEntry.productOptionName).isNull()
            assertThat(dbEntry.fieldName).isEqualTo(fieldName)
            assertThat(dbEntry.fieldType).isEqualTo(fieldType)
            assertThat(dbEntry.beforeValue).isNull()
            assertThat(dbEntry.afterValue).isEqualTo(afterValue)
        }
    }

    @Test
    fun `entity can be persisted with product option reference`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val productOptionName = "Red / Large"

        val entry = transactor.callPrimary { session ->
            createChangeHistoryEntry(
                session = session,
                productOptionToken = productOptionToken,
                productOptionName = productOptionName,
            )
        }

        transactor.callPrimary { session ->
            val dbEntry = loadEntry(session, entry)

            assertThat(dbEntry.productOptionToken).isEqualTo(productOptionToken)
            assertThat(dbEntry.productOptionName).isEqualTo(productOptionName)
        }
    }

    @Test
    fun `entity with user token is persisted correctly`() {
        val userToken = Token.generate<USER>()

        val entry = transactor.callPrimary { session ->
            createChangeHistoryEntry(session, changeUserToken = userToken)
        }

        transactor.callPrimary { session ->
            val dbEntry = loadEntry(session, entry)

            assertThat(dbEntry.changeUserToken).isEqualTo(userToken)
            assertThat(dbEntry.changeApiPartnerToken).isNull()
        }
    }

    @Test
    fun `entity with api partner token is persisted correctly`() {
        val apiPartnerToken = Token.generate<API_PARTNER>()

        val entry = transactor.callPrimary { session ->
            createChangeHistoryEntry(session, changeApiPartnerToken = apiPartnerToken)
        }

        transactor.callPrimary { session ->
            val dbEntry = loadEntry(session, entry)

            assertThat(dbEntry.changeUserToken).isNull()
            assertThat(dbEntry.changeApiPartnerToken).isEqualTo(apiPartnerToken)
        }
    }

    @Test
    fun `entity handles all change operations`() {
        val productToken = Token.generate<PRODUCT>()

        ChangeOperation.entries.forEach { operation ->
            val entry = transactor.callPrimary { session ->
                createChangeHistoryEntry(
                    session = session,
                    productToken = productToken,
                    changeOperation = operation,
                    fieldName = "testField",
                    beforeValue = "before",
                    afterValue = "after",
                )
            }

            transactor.callPrimary { session ->
                val dbEntry = loadEntry(session, entry)
                assertThat(dbEntry.changeOperation).isEqualTo(operation)
            }
        }
    }

    @Test
    fun `entity persists field changes with before and after values`() {
        val productToken = Token.generate<PRODUCT>()
        val beforeValue = "Original Value"
        val afterValue = "Updated Value"

        val entry = transactor.callPrimary { session ->
            createChangeHistoryEntry(
                session = session,
                productToken = productToken,
                changeOperation = ChangeOperation.MODIFIED,
                beforeValue = beforeValue,
                afterValue = afterValue,
            )
        }

        transactor.callPrimary { session ->
            val dbEntry = loadEntry(session, entry)

            assertThat(dbEntry.beforeValue).isEqualTo(beforeValue)
            assertThat(dbEntry.afterValue).isEqualTo(afterValue)
            assertThat(dbEntry.changeOperation).isEqualTo(ChangeOperation.MODIFIED)
        }
    }

    private fun loadEntry(session: ReadSession, entry: DbProductChangeHistoryEntry): DbProductChangeHistoryEntry {
        return checkNotNull(
            ProductChangeHistoryEntryQueries.findByProductTokenAndTokenOrNull(session, entry.productToken, entry.token),
        )
    }

    private fun createChangeHistoryEntry(
        session: WriteSession,
        token: Token<PRODUCT_CHANGE_HISTORY_ENTRY> = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
        productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
        versionId: String = "version123",
        changedAt: DateTime = clock.currentDateTime(),
        entityName: String = "DbCatalogProduct",
        entityIdentifier: String = productToken.id,
        changeOperation: ChangeOperation = ChangeOperation.ADDED,
        changeSource: Product.CreatedWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        changeUserToken: Token<USER>? = null,
        changeApiPartnerToken: Token<API_PARTNER>? = null,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        productOptionName: String? = null,
        fieldName: String = "title",
        fieldType: FieldType = FieldType.LIFECYCLE_STATE,
        beforeValue: String? = null,
        afterValue: String? = null,
        mdc: String = "MDC_OP_TOKEN",
        mdcRop: String = "MDC_ROP_TOKEN",
    ): DbProductChangeHistoryEntry {
        val entry = DbProductChangeHistoryEntry(
            token = token,
            productToken = productToken,
            versionId = versionId,
            changedAt = changedAt,
            entityTableName = entityName,
            entityIdentifier = entityIdentifier,
            changeOperation = changeOperation,
            changeSource = changeSource,
            changeUserToken = changeUserToken,
            changeApiPartnerToken = changeApiPartnerToken,
            productOptionToken = productOptionToken,
            productOptionName = productOptionName,
            fieldName = fieldName,
            fieldType = fieldType,
            beforeValue = beforeValue,
            afterValue = afterValue,
            mdc = mdc,
            mdcRop = mdcRop,
        )
        session.save(entry)
        return entry
    }
}
