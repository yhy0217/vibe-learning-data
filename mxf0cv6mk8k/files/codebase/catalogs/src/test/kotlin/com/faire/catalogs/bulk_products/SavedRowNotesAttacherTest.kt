package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.SavedRowNotesAttacher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RUN_TOKEN = "bpir_test"
private const val PRODUCT_NAME = "Cool Blanket"
private const val PRODUCT_TOKEN = "p_phmm6ws5rz"
private const val DRAFT_NOTE = "Saved as Draft: add an image to publish"
private const val ENGLISH_DRAFT_NOTE = "Saved as Draft: add an image to publish (en)"
private const val INVENTORY_NOTE = "Inventory might have changed since the sheet was downloaded."
private const val ROW_ERROR = "Value for Product Name exceeds max length of 60"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class SavedRowNotesAttacherTest {

    @Test
    fun `saved row with a note carries that note as its only issue`() {
        val note = noteLog(rowNumber = 4, message = DRAFT_NOTE, englishMessage = ENGLISH_DRAFT_NOTE)
        val success = successLog(rowNumber = 4)

        val logs = SavedRowNotesAttacher.attachNotesToSavedRows(listOf(note, success))

        assertThat(logs).containsExactly(
            note,
            success.copy(
                issues = listOf(BulkProductImportIssue(message = DRAFT_NOTE, englishMessage = ENGLISH_DRAFT_NOTE)),
            ),
        )
    }

    @Test
    fun `each row of a product gets its own notes in insertion order`() {
        val firstRowDraftNote = noteLog(rowNumber = 4, message = DRAFT_NOTE)
        val firstRowInventoryNote = noteLog(rowNumber = 4, message = INVENTORY_NOTE)
        val secondRowInventoryNote = noteLog(rowNumber = 5, message = INVENTORY_NOTE)
        val firstRowSuccess = successLog(rowNumber = 4)
        val secondRowSuccess = successLog(rowNumber = 5)

        val logs = SavedRowNotesAttacher.attachNotesToSavedRows(
            listOf(
                firstRowDraftNote,
                firstRowInventoryNote,
                firstRowSuccess,
                secondRowInventoryNote,
                secondRowSuccess,
            ),
        )

        assertThat(logs).containsExactly(
            firstRowDraftNote,
            firstRowInventoryNote,
            firstRowSuccess.copy(
                issues = listOf(
                    BulkProductImportIssue(message = DRAFT_NOTE),
                    BulkProductImportIssue(message = INVENTORY_NOTE),
                ),
            ),
            secondRowInventoryNote,
            secondRowSuccess.copy(issues = listOf(BulkProductImportIssue(message = INVENTORY_NOTE))),
        )
    }

    @Test
    fun `note on a row that errored is not attached anywhere`() {
        val note = noteLog(rowNumber = 4, message = DRAFT_NOTE)
        val error = EntityLevelBulkProductImportRunLog(
            runToken = RUN_TOKEN,
            rowNumber = 4,
            productName = PRODUCT_NAME,
            status = ERROR_INVALID_ROW,
            statusMessage = ROW_ERROR,
            englishStatusMessage = ROW_ERROR,
            issues = listOf(BulkProductImportIssue(message = ROW_ERROR, englishMessage = ROW_ERROR)),
        )
        val otherRowSuccess = successLog(rowNumber = 5)

        val logs = SavedRowNotesAttacher.attachNotesToSavedRows(listOf(note, error, otherRowSuccess))

        assertThat(logs).containsExactly(note, error, otherRowSuccess)
    }

    @Test
    fun `saved rows without notes keep an empty issues list`() {
        val note = noteLog(rowNumber = 4, message = DRAFT_NOTE)
        val noteRowSuccess = successLog(rowNumber = 4)
        val otherRowSuccess = successLog(rowNumber = 5)

        val logs = SavedRowNotesAttacher.attachNotesToSavedRows(listOf(note, noteRowSuccess, otherRowSuccess))

        assertThat(logs.last().issues).isEmpty()
    }

    @Test
    fun `only issues change and every other field of the saved row stays the same`() {
        val note = noteLog(rowNumber = 4, message = DRAFT_NOTE)
        val success = successLog(rowNumber = 4)

        val attachedSuccess = SavedRowNotesAttacher.attachNotesToSavedRows(listOf(note, success)).last()

        assertThat(attachedSuccess.copy(issues = listOf())).isEqualTo(success)
    }

    @Test
    fun `note written after the success line of its row is still attached`() {
        val success = successLog(rowNumber = 4)
        val note = noteLog(rowNumber = 4, message = DRAFT_NOTE)

        val logs = SavedRowNotesAttacher.attachNotesToSavedRows(listOf(success, note))

        assertThat(logs).containsExactly(
            success.copy(issues = listOf(BulkProductImportIssue(message = DRAFT_NOTE))),
            note,
        )
    }

    @Test
    fun `logs without notes are returned unchanged`() {
        val logs = listOf(successLog(rowNumber = 4), successLog(rowNumber = 5))

        assertThat(SavedRowNotesAttacher.attachNotesToSavedRows(logs)).isEqualTo(logs)
    }

    private fun noteLog(
        rowNumber: Int,
        message: String,
        englishMessage: String? = null,
    ): EntityLevelBulkProductImportRunLog {
        return EntityLevelBulkProductImportRunLog(
            runToken = RUN_TOKEN,
            rowNumber = rowNumber,
            productName = PRODUCT_NAME,
            status = ROW_WARNING,
            statusMessage = message,
            englishStatusMessage = englishMessage,
            issues = listOf(BulkProductImportIssue(message = message, englishMessage = englishMessage)),
        )
    }

    private fun successLog(rowNumber: Int): EntityLevelBulkProductImportRunLog {
        return EntityLevelBulkProductImportRunLog(
            runToken = RUN_TOKEN,
            rowNumber = rowNumber,
            productName = PRODUCT_NAME,
            productToken = PRODUCT_TOKEN,
            status = ROW_SUCCESS,
            action = ENTITY_CREATED,
        )
    }
}
