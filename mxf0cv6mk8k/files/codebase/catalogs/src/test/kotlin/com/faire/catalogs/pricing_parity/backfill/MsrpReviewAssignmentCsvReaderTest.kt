package com.faire.catalogs.pricing_parity.backfill

import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val CSV_HEADER = "review_token,initial_reviewer_token,qa_reviewer_token"

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewAssignmentCsvReaderTest {

    private val reviewToken = Token.generate<MSRP_REVIEW_ITEM>()
    private val initialReviewerToken = Token.generate<USER>()
    private val qaReviewerToken = Token.generate<USER>()

    @Test
    fun `isHeaderLine identifies the header row`() {
        assertThat(MsrpReviewAssignmentCsvReader.isHeaderLine(CSV_HEADER)).isTrue()
    }

    @Test
    fun `isHeaderLine is case-insensitive on the first cell`() {
        assertThat(MsrpReviewAssignmentCsvReader.isHeaderLine("REVIEW_TOKEN,initial_reviewer_token,qa_reviewer_token"))
            .isTrue()
    }

    @Test
    fun `isHeaderLine returns false for a data row`() {
        assertThat(MsrpReviewAssignmentCsvReader.isHeaderLine(dataRow(reviewToken = reviewToken.id))).isFalse()
    }

    @Test
    fun `validateHeader accepts the expected header`() {
        MsrpReviewAssignmentCsvReader.validateHeader(CSV_HEADER)
    }

    @Test
    fun `validateHeader tolerates surrounding whitespace on cells`() {
        MsrpReviewAssignmentCsvReader.validateHeader(" review_token , initial_reviewer_token , qa_reviewer_token ")
    }

    @Test
    fun `validateHeader is case-insensitive on column names`() {
        MsrpReviewAssignmentCsvReader.validateHeader("REVIEW_TOKEN,Initial_Reviewer_Token,QA_REVIEWER_TOKEN")
    }

    @Test
    fun `validateHeader rejects a header with missing columns`() {
        assertThatThrownBy {
            MsrpReviewAssignmentCsvReader.validateHeader("review_token,initial_reviewer_token")
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `validateHeader rejects a header with columns out of order`() {
        assertThatThrownBy {
            MsrpReviewAssignmentCsvReader.validateHeader("initial_reviewer_token,review_token,qa_reviewer_token")
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `validateHeader rejects a header with an unexpected column name`() {
        assertThatThrownBy {
            MsrpReviewAssignmentCsvReader.validateHeader("review_token,initial_reviewer_token,reviewer_token")
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `parse populates both reviewer tokens when present`() {
        val row = MsrpReviewAssignmentCsvReader.parse(
            dataRow(
                reviewToken = reviewToken.id,
                initialReviewerToken = initialReviewerToken.id,
                qaReviewerToken = qaReviewerToken.id,
            ),
        )

        assertThat(row).isEqualTo(
            MsrpReviewAssignmentCsvRow(
                reviewToken = reviewToken,
                initialReviewerToken = initialReviewerToken,
                qaReviewerToken = qaReviewerToken,
            ),
        )
    }

    @Test
    fun `parse trims surrounding whitespace on cells`() {
        val row = MsrpReviewAssignmentCsvReader.parse(
            " ${reviewToken.id} , ${initialReviewerToken.id} , ${qaReviewerToken.id} ",
        )

        assertThat(row?.reviewToken).isEqualTo(reviewToken)
        assertThat(row?.initialReviewerToken).isEqualTo(initialReviewerToken)
        assertThat(row?.qaReviewerToken).isEqualTo(qaReviewerToken)
    }

    @Test
    fun `parse leaves reviewer tokens null when the reviewer columns are blank`() {
        val row = MsrpReviewAssignmentCsvReader.parse(dataRow(reviewToken = reviewToken.id))

        assertThat(row?.reviewToken).isEqualTo(reviewToken)
        assertThat(row?.initialReviewerToken).isNull()
        assertThat(row?.qaReviewerToken).isNull()
    }

    @Test
    fun `parse leaves a reviewer token null when its value is not a valid user token`() {
        val row = MsrpReviewAssignmentCsvReader.parse(
            dataRow(
                reviewToken = reviewToken.id,
                initialReviewerToken = "not-a-user-token",
                qaReviewerToken = qaReviewerToken.id,
            ),
        )

        assertThat(row?.reviewToken).isEqualTo(reviewToken)
        assertThat(row?.initialReviewerToken).isNull()
        assertThat(row?.qaReviewerToken).isEqualTo(qaReviewerToken)
    }

    @Test
    fun `parse returns null for a blank line`() {
        assertThat(MsrpReviewAssignmentCsvReader.parse("   ")).isNull()
    }

    @Test
    fun `parse returns null when the review token is empty`() {
        assertThat(MsrpReviewAssignmentCsvReader.parse(dataRow(reviewToken = ""))).isNull()
    }

    @Test
    fun `parse returns null when the review token is not a valid review item token`() {
        assertThat(MsrpReviewAssignmentCsvReader.parse(dataRow(reviewToken = "not-a-review-token"))).isNull()
    }

    @Test
    fun `parse returns null when the column count is unexpected`() {
        assertThat(MsrpReviewAssignmentCsvReader.parse("${reviewToken.id},${initialReviewerToken.id}")).isNull()
    }

    @Test
    fun `parse keeps a quoted comma within a single cell`() {
        val row = MsrpReviewAssignmentCsvReader.parse("${reviewToken.id},\"foo,bar\",")

        assertThat(row?.reviewToken).isEqualTo(reviewToken)
        assertThat(row?.initialReviewerToken).isNull()
        assertThat(row?.qaReviewerToken).isNull()
    }

    private fun dataRow(
        reviewToken: String,
        initialReviewerToken: String = "",
        qaReviewerToken: String = "",
    ): String = listOf(reviewToken, initialReviewerToken, qaReviewerToken).joinToString(",")
}
