package com.faire.catalogs.product_change_history.recording

import com.faire.api.isInstanceOf
import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryEnricher
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor.PersistResult
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor.PersistResult.ALREADY_EXISTED
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor.PersistResult.PERSISTED
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryRecorder
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryValidationException
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryRecordingInstrumentation
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistorySettingsChecker
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryValidator
import com.faire.catalogs.product_change_history.service.recording.RawProductChangeHistoryEntry
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.SimpleTestTransactor
import com.faire.persistence.StubWriteSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryEntryRecorderTest {
    private lateinit var productChangeHistoryEntryRecorder: ProductChangeHistoryEntryRecorder

    private lateinit var persistResultsToReturn: MutableList<PersistResult>

    private lateinit var instrumentationCalledFor: MutableList<EnrichedProductChangeHistoryEntry>

    private lateinit var fakeSettingsChecker: FakeSettingsChecker

    private val entryValidator = mockk<ProductChangeHistoryValidator>(relaxed = true)

    private val testProductToken = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        persistResultsToReturn = mutableListOf()
        instrumentationCalledFor = mutableListOf()
        fakeSettingsChecker = FakeSettingsChecker(isFieldTypeEnabled = true)

        productChangeHistoryEntryRecorder = ProductChangeHistoryEntryRecorder(
            transactor = SimpleTestTransactor(StubWriteSession()),
            entryEnricher = FakeEntryEnricher(testProductToken),
            entryValidator = entryValidator,
            entryPersistor = FakeEntryPersistor(persistResultsToReturn),
            instrumentation = FakeInstrumentation(instrumentationCalledFor),
            settingsChecker = fakeSettingsChecker,
        )
    }

    @Test
    fun `when persistor returns PERSISTED, instrumentation is called`() {
        persistResultsToReturn.add(PERSISTED)

        productChangeHistoryEntryRecorder.recordEntry(createRawEntry())

        assertThat(instrumentationCalledFor).hasSize(1)
    }

    @Test
    fun `when persistor returns ALREADY_EXISTED, instrumentation is not called`() {
        persistResultsToReturn.add(ALREADY_EXISTED)

        productChangeHistoryEntryRecorder.recordEntry(createRawEntry())

        assertThat(instrumentationCalledFor).isEmpty()
    }

    @Test
    fun `when the enriched entry has validation issues, it is not persisted`() {
        every { entryValidator.validate(any()) }.throws(
            ProductChangeHistoryEntryValidationException("Validation failed", listOf("example error")),
        )

        assertThatThrownBy {
            productChangeHistoryEntryRecorder.recordEntry(createRawEntry())
        }.isInstanceOf<ProductChangeHistoryEntryValidationException>()

        assertThat(instrumentationCalledFor).isEmpty()
    }

    @Test
    fun `when field type is disabled for product, recording does not proceed`() {
        fakeSettingsChecker.isFieldTypeEnabled = false

        persistResultsToReturn.add(PERSISTED)

        productChangeHistoryEntryRecorder.recordEntry(createRawEntry())

        assertThat(instrumentationCalledFor).isEmpty()
        assertThat(persistResultsToReturn).hasSize(1)
    }

    @Test
    fun `when field type is enabled for product, recording proceeds normally`() {
        assertRecordingPersistsEntry()
    }

    private fun assertRecordingPersistsEntry() {
        persistResultsToReturn.add(PERSISTED)

        productChangeHistoryEntryRecorder.recordEntry(createRawEntry())

        assertThat(instrumentationCalledFor).hasSize(1)
        assertThat(persistResultsToReturn).isEmpty()
    }

    private fun createRawEntry(): RawProductChangeHistoryEntry = RawProductChangeHistoryEntry(
        token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
        entityTableName = "products",
        entityId = Id.of(1L),
        productToken = Token.generate<PRODUCT>(),
        productOptionToken = null,
        fieldName = "lifecycleState",
        fieldType = ProductFieldChange.FieldType.LIFECYCLE_STATE,
        oldValue = null,
        newValue = Product.LifecycleState.PUBLISHED,
        changedAt = TestClock().currentTimeMillis(),
        changeOperation = ProductFieldChange.ChangeOperation.ADDED,
        changeSource = ProductCreationSource(
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdByUserToken = Token.generate<USER>().id,
        ),
        mdcOp = null,
        mdcRop = null,
        inventoryLocationToken = null,
    )

    private class FakeEntryEnricher(
        private val productToken: Token<PRODUCT>,
    ) : ProductChangeHistoryEntryEnricher {
        override fun enrichRawEntry(raw: RawProductChangeHistoryEntry): EnrichedProductChangeHistoryEntry {
            return EnrichedProductChangeHistoryEntry(
                token = raw.token,
                productToken = productToken,
                versionId = "FAKE_VERSION_ID",
                changedAt = DateTime(raw.changedAt),
                entityTableName = raw.entityTableName,
                entityIdentifier = raw.entityId.longValue().toString(),
                changeOperation = raw.changeOperation,
                changeSource = raw.changeSource?.createdWith,
                changeUserToken = null,
                changeApiPartnerToken = null,
                productOptionToken = null,
                productOptionName = null,
                fieldName = raw.fieldName,
                fieldType = raw.fieldType,
                beforeValue = null,
                afterValue = null,
                mdcOp = raw.mdcOp,
                mdcRop = raw.mdcRop,
                inventoryLocationToken = null,
            )
        }
    }

    private class FakeEntryPersistor(
        private val persistResultsToReturn: MutableList<PersistResult>,
    ) : ProductChangeHistoryEntryPersistor {
        override fun persist(session: WriteSession, entry: EnrichedProductChangeHistoryEntry): PersistResult {
            return if (persistResultsToReturn.isNotEmpty()) {
                persistResultsToReturn.removeAt(0)
            } else {
                PERSISTED
            }
        }
    }

    private class FakeInstrumentation(
        val instrumentationCalledFor: MutableList<EnrichedProductChangeHistoryEntry>,
    ) : ProductChangeHistoryRecordingInstrumentation {
        override fun recordedEntry(enrichedEntry: EnrichedProductChangeHistoryEntry) {
            instrumentationCalledFor.add(enrichedEntry)
        }
    }

    private class FakeSettingsChecker(
        var isFieldTypeEnabled: Boolean,
    ) : ProductChangeHistorySettingsChecker {
        override fun isRecordingEnabledForFieldType(
            productToken: Token<PRODUCT>,
            fieldType: ProductFieldChange.FieldType,
        ): Boolean {
            return isFieldTypeEnabled
        }
    }
}
