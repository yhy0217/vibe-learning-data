package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.persistence.queries.CreatedProductOutcomeLogQueries.CreatedProductOutcomeLog
import com.faire.catalogs.bulk_products.service.BulkImportLiveOutcome
import com.faire.catalogs.bulk_products.service.BulkImportLiveOutcomeTally
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.data.BulkProductImportIssue.Code
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.REQUESTED
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.SYSTEM
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.BulkProductImportRunOverview.LiveOutcomeCounts
import com.faire.proto.data.Product.LifecycleState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_phmm6ws5rz"
private const val OTHER_PRODUCT_TOKEN = "p_4k2nq8vdxa"
private const val THIRD_PRODUCT_TOKEN = "p_7tz3mw9qcb"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportLiveOutcomeTallyTest {
    @Test
    fun `requested draft without issues is ready`() {
        val counts = calculate(listOf(createdLog(rowNumber = 2, draftOrigin = REQUESTED)))

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 1, missingFieldsCount = 0, publishedCount = 0))
    }

    @Test
    fun `system draft is missing`() {
        val counts = calculate(listOf(createdLog(rowNumber = 2, draftOrigin = SYSTEM)))

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 0, missingFieldsCount = 1, publishedCount = 0))
    }

    @Test
    fun `requested draft with a blocking issue on its row is missing`() {
        val counts = calculate(
            listOf(
                createdLog(rowNumber = 2, draftOrigin = REQUESTED),
                warningLog(rowNumber = 2, errorCode = Code.DRAFT_MISSING_IMAGE),
            ),
        )

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 0, missingFieldsCount = 1, publishedCount = 0))
    }

    @Test
    fun `informational note does not block a requested draft`() {
        val counts = calculate(
            listOf(
                createdLog(rowNumber = 2, draftOrigin = REQUESTED),
                warningLog(rowNumber = 2, errorCode = Code.NOTE_INVENTORY_STALE),
            ),
        )

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 1, missingFieldsCount = 0, publishedCount = 0))
    }

    @Test
    fun `created product that is now published counts as published`() {
        val counts = calculate(
            logs = listOf(createdLog(rowNumber = 2, draftOrigin = REQUESTED)),
            lifecycleState = LifecycleState.PUBLISHED,
        )

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 0, missingFieldsCount = 0, publishedCount = 1))
    }

    @Test
    fun `created draft that is not in the product catalog yet is counted from its log`() {
        val counts = countsFor(
            logs = listOf(createdLog(rowNumber = 2, draftOrigin = REQUESTED)),
            lifecycleStateByProductToken = mapOf(),
        )

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 1, missingFieldsCount = 0, publishedCount = 0))
    }

    @Test
    fun `created published product that is not in the product catalog yet counts as published`() {
        val counts = countsFor(
            logs = listOf(createdLog(rowNumber = 2, draftOrigin = null, action = ENTITY_CREATED)),
            lifecycleStateByProductToken = mapOf(),
        )

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 0, missingFieldsCount = 0, publishedCount = 1))
    }

    @Test
    fun `product tokens of an outcome follow row order even when chunks logged out of order`() {
        val outcomes = BulkImportLiveOutcomeTally()
            .apply {
                add(
                    listOf(
                        createdLog(rowNumber = 4, draftOrigin = REQUESTED, productToken = OTHER_PRODUCT_TOKEN),
                        createdLog(rowNumber = 3, draftOrigin = SYSTEM),
                        createdLog(rowNumber = 2, draftOrigin = REQUESTED, productToken = THIRD_PRODUCT_TOKEN),
                    ),
                )
            }
            .classify(mapOf())

        assertThat(outcomes.productTokensInRowOrder(BulkImportLiveOutcome.READY_TO_PUBLISH))
            .containsExactly(THIRD_PRODUCT_TOKEN, OTHER_PRODUCT_TOKEN)
        assertThat(outcomes.productTokensInRowOrder(BulkImportLiveOutcome.MISSING_FIELDS))
            .containsExactly(PRODUCT_TOKEN)
    }

    @Test
    fun `a blocking note read on a later page still marks the product as missing`() {
        val tally = BulkImportLiveOutcomeTally()
        tally.add(listOf(createdLog(rowNumber = 2, draftOrigin = REQUESTED)))
        tally.add(listOf(warningLog(rowNumber = 2, errorCode = Code.DRAFT_MISSING_IMAGE)))

        assertThat(tally.classify(mapOf(PRODUCT_TOKEN to LifecycleState.DRAFT)).toCounts())
            .isEqualTo(LiveOutcomeCounts(readyToPublishCount = 0, missingFieldsCount = 1, publishedCount = 0))
    }

    @Test
    fun `product spread over several rows counts once and keeps issues from any of its rows`() {
        val counts = countsFor(
            logs = listOf(
                createdLog(rowNumber = 2, draftOrigin = REQUESTED),
                createdLog(rowNumber = 3, draftOrigin = REQUESTED),
                warningLog(rowNumber = 3, errorCode = Code.DRAFT_MISSING_PRICES),
                createdLog(rowNumber = 4, draftOrigin = REQUESTED, productToken = OTHER_PRODUCT_TOKEN),
                createdLog(rowNumber = 5, draftOrigin = REQUESTED, productToken = OTHER_PRODUCT_TOKEN),
            ),
            lifecycleStateByProductToken = mapOf(
                PRODUCT_TOKEN to LifecycleState.DRAFT,
                OTHER_PRODUCT_TOKEN to LifecycleState.DRAFT,
            ),
        )

        assertThat(counts).isEqualTo(LiveOutcomeCounts(readyToPublishCount = 1, missingFieldsCount = 1, publishedCount = 0))
    }

    private fun countsFor(
        logs: List<CreatedProductOutcomeLog>,
        lifecycleStateByProductToken: Map<String, LifecycleState>,
    ): LiveOutcomeCounts = BulkImportLiveOutcomeTally()
        .apply { add(logs) }
        .classify(lifecycleStateByProductToken)
        .toCounts()

    private fun calculate(
        logs: List<CreatedProductOutcomeLog>,
        lifecycleState: LifecycleState = LifecycleState.DRAFT,
    ): LiveOutcomeCounts = countsFor(
        logs = logs,
        lifecycleStateByProductToken = mapOf(PRODUCT_TOKEN to lifecycleState),
    )

    private fun createdLog(
        rowNumber: Int,
        draftOrigin: DraftOrigin?,
        productToken: String = PRODUCT_TOKEN,
        action: EntityAction = ENTITY_CREATED_DRAFT,
    ): CreatedProductOutcomeLog = CreatedProductOutcomeLog(
        id = Id.of(rowNumber.toLong()),
        status = ROW_SUCCESS,
        rowNumber = rowNumber,
        rootEntityToken = productToken,
        rootEntityAction = action,
        rowKey = productToken,
        draftOrigin = draftOrigin,
        errorCode = null,
    )

    private fun warningLog(
        rowNumber: Int,
        errorCode: Code,
    ): CreatedProductOutcomeLog = CreatedProductOutcomeLog(
        id = Id.of(rowNumber.toLong()),
        status = ROW_WARNING,
        rowNumber = rowNumber,
        rootEntityToken = null,
        rootEntityAction = null,
        rowKey = PRODUCT_TOKEN,
        draftOrigin = null,
        errorCode = errorCode,
    )
}
