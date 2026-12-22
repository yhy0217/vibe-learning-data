package com.faire.catalogs.product_change_history.recording.metrics

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.service.recording.metrics.ProductChangeHistoryEntriesRecordedCounterMetric
import com.faire.catalogs.product_change_history.service.recording.metrics.ProductChangeHistoryEntryRecordingLatencyMetric
import com.faire.catalogs.product_change_history.service.recording.metrics.RealProductChangeHistoryRecordingInstrumentation
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RealProductChangeHistoryRecordingInstrumentationTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var instrumentation: RealProductChangeHistoryRecordingInstrumentation

    @Test
    fun `records latency and counter metrics with correct labels`() {
        val entry = createEntry(
            entityName = "DbCatalogProduct",
            fieldName = "description",
            changeOperation = ChangeOperation.MODIFIED,
            changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        )

        instrumentation.recordedEntry(entry)

        assertLatencyMetric(entry)
        assertCounterMetric(entry)
    }

    @Test
    fun `records metrics for ADDED operation`() {
        val entry = createEntry(
            entityName = "DbCatalogProductOption",
            fieldName = "price",
            changeOperation = ChangeOperation.ADDED,
            changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        )

        instrumentation.recordedEntry(entry)

        assertCounterMetric(entry)
    }

    @Test
    fun `records metrics for REMOVED operation`() {
        val entry = createEntry(
            entityName = "DbCatalogProduct",
            fieldName = "image",
            changeOperation = ChangeOperation.REMOVED,
            changeSource = Product.CreatedWith.EXTERNAL_API,
        )

        instrumentation.recordedEntry(entry)

        assertCounterMetric(entry)
    }

    @Test
    fun `records metrics with null changeSource`() {
        val entry = createEntry(
            entityName = "DbCatalogProduct",
            fieldName = "name",
            changeOperation = ChangeOperation.MODIFIED,
            changeSource = null,
        )

        instrumentation.recordedEntry(entry)

        assertCounterMetric(entry)
    }

    @Test
    fun `records metrics for entries with product option data`() {
        val entry = createEntry(
            entityName = "DbCatalogProductOption",
            fieldName = "inventory",
            changeOperation = ChangeOperation.MODIFIED,
            changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = "Red / Large",
        )

        instrumentation.recordedEntry(entry)

        assertCounterMetric(entry)
    }

    private fun assertLatencyMetric(entry: EnrichedProductChangeHistoryEntry) {
        assertThatMetric(ProductChangeHistoryEntryRecordingLatencyMetric)
            .withLabels(
                ProductChangeHistoryEntryRecordingLatencyMetric.Labels.ENTITY_NAME withValue entry.entityTableName,
                ProductChangeHistoryEntryRecordingLatencyMetric.Labels.FIELD_NAME withValue entry.fieldName,
                ProductChangeHistoryEntryRecordingLatencyMetric.Labels.CHANGE_OPERATION withValue entry.changeOperation,
                ProductChangeHistoryEntryRecordingLatencyMetric.Labels.CHANGE_SOURCE withValue entry.changeSource,
            )
            .recordedAtLeastOneMetric()
    }

    private fun assertCounterMetric(entry: EnrichedProductChangeHistoryEntry) {
        assertThatMetric(ProductChangeHistoryEntriesRecordedCounterMetric)
            .withLabels(
                ProductChangeHistoryEntriesRecordedCounterMetric.Labels.ENTITY_NAME withValue entry.entityTableName,
                ProductChangeHistoryEntriesRecordedCounterMetric.Labels.FIELD_NAME withValue entry.fieldName,
                ProductChangeHistoryEntriesRecordedCounterMetric.Labels.CHANGE_OPERATION withValue entry.changeOperation,
                ProductChangeHistoryEntriesRecordedCounterMetric.Labels.CHANGE_SOURCE withValue entry.changeSource,
            )
            .recordedAtLeastOneMetric()
    }

    private fun createEntry(
        changedAt: DateTime = clock.currentDateTime(),
        entityName: String,
        fieldName: String,
        changeOperation: ChangeOperation,
        changeSource: Product.CreatedWith?,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        productOptionName: String? = null,
    ): EnrichedProductChangeHistoryEntry = EnrichedProductChangeHistoryEntry(
        token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
        productToken = Token.generate<PRODUCT>(),
        versionId = "version-123",
        changedAt = changedAt,
        entityTableName = entityName,
        entityIdentifier = "entity-id-123",
        changeOperation = changeOperation,
        changeSource = changeSource,
        changeUserToken = Token.generate<USER>(),
        changeApiPartnerToken = null,
        productOptionToken = productOptionToken,
        productOptionName = productOptionName,
        fieldName = fieldName,
        fieldType = FieldType.LIFECYCLE_STATE,
        beforeValue = """{"old":"value"}""",
        afterValue = """{"new":"value"}""",
        mdcOp = "mdc-op-123",
        mdcRop = "mdc-pop-123",
        inventoryLocationToken = null,
    )
}
