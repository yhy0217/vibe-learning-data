package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoAssignmentAuditTest {

    @Test
    fun `of should record each assigned photo against its product's first row in display order`() {
        val resolution = PhotoResolution(
            assignments = mapOf(
                4 to listOf(
                    PhotoAssignment("bc-01.jpg", BulkImageMatcher.SKU, PhotoMatchTier.EXACT, stayDraft = false),
                    PhotoAssignment("bc-01_2.jpg", BulkImageMatcher.STYLE_CODE, PhotoMatchTier.LIKELY, stayDraft = true),
                ),
                9 to listOf(PhotoAssignment("red_cape.jpg", matcher = null, tier = PhotoMatchTier.EXACT, stayDraft = false)),
            ),
            unassigned = listOf(),
        )

        val audit = PhotoAssignmentAudit.of(resolution)

        assertThat(audit.assignedImagesByRowNumber).isEqualTo(
            mapOf(
                4 to listOf(
                    assignedImage(key = "bc-01.jpg", rowNumber = 4, matcherName = "SKU", stayDraft = false),
                    assignedImage(key = "bc-01_2.jpg", rowNumber = 4, matcherName = "STYLE_CODE", stayDraft = true),
                ),
                9 to listOf(
                    assignedImage(
                        key = "red_cape.jpg",
                        rowNumber = 9,
                        matcherName = AssignedImage.PRODUCT_NAME_MATCHER_NAME,
                        stayDraft = false,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `of should record a photo given to options under the product slot and then one option slot per option row`() {
        val assignment = PhotoAssignment(
            key = "ab1234_red.jpg",
            matcher = BulkImageMatcher.STYLE_CODE,
            tier = PhotoMatchTier.EXACT,
            stayDraft = false,
            optionRowNumbers = listOf(5, 7),
        )
        val resolution = PhotoResolution(assignments = mapOf(4 to listOf(assignment)), unassigned = listOf())

        val audit = PhotoAssignmentAudit.of(resolution)

        assertThat(audit.assignedImagesByRowNumber.getValue(4).map { it.slot to it.rowNumber }).containsExactly(
            AssignedImage.PRODUCT_SLOT to 4,
            AssignedImage.OPTION_SLOT to 5,
            AssignedImage.OPTION_SLOT to 7,
        )
        assertThat(audit.assignedImagesByRowNumber.getValue(4)).allSatisfy { image ->
            assertThat(image.key).isEqualTo("ab1234_red.jpg")
            assertThat(image.matcherName).isEqualTo("STYLE_CODE")
        }
    }

    @Test
    fun `the legacy product-name matcher name should differ from every rule matcher name`() {
        assertThat(AssignedImage.PRODUCT_NAME_MATCHER_NAME).isNotIn(BulkImageMatcher.entries.map { it.name })
    }

    @Test
    fun `of should record every unassigned photo with its reason and candidate count`() {
        val resolution = PhotoResolution(
            assignments = mapOf(),
            unassigned = listOf(
                UnassignedPhoto(key = "cape.jpg", reason = UnassignedPhotoReason.AMBIGUOUS, candidateCount = 3),
                UnassignedPhoto(key = "zz.jpg", reason = UnassignedPhotoReason.NO_CANDIDATE, candidateCount = 0),
            ),
        )

        val audit = PhotoAssignmentAudit.of(resolution)

        assertThat(audit).isEqualTo(
            PhotoAssignmentAudit(
                assignedImagesByRowNumber = mapOf(),
                unassignedImages = listOf(
                    PhotoAssignmentAudit.UnassignedImage(key = "cape.jpg", reason = "AMBIGUOUS", candidateCount = 3),
                    PhotoAssignmentAudit.UnassignedImage(key = "zz.jpg", reason = "NO_CANDIDATE", candidateCount = 0),
                ),
            ),
        )
    }

    private fun assignedImage(key: String, rowNumber: Int, matcherName: String, stayDraft: Boolean): AssignedImage {
        return AssignedImage(
            key = key,
            rowNumber = rowNumber,
            slot = AssignedImage.PRODUCT_SLOT,
            matcherName = matcherName,
            stayDraft = stayDraft,
        )
    }
}
