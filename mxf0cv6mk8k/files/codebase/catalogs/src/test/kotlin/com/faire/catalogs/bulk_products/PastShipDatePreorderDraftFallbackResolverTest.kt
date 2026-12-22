package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.validators.RecordingImportLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUESTED_DRAFT_PAST_SHIP_DATE_WARNING = "Draft: ship by date was in the past"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PastShipDatePreorderDraftFallbackResolverTest {
    private val clock = TestClock(DateTime(2026, 9, 29, 12, 0, DateTimeZone.UTC))
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val resolver = PastShipDatePreorderDraftFallbackResolver(clock, stringTranslator)

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get("xlsx_bulk_uploader.warning.requested_draft_past_ship_date") } returns
            REQUESTED_DRAFT_PAST_SHIP_DATE_WARNING
    }

    @Test
    fun `does not draft a published sibling and uses requested copy when only an already-Draft row has a past ship date`() {
        val pastShipBy = clock.currentDateTime().minusDays(5)
        val draftData = ProductOrOptionData(
            status = ProductOrOptionStatus.DRAFT,
            preorderable = true,
            shipByStartDate = pastShipBy,
        )
        val publishedData = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            preorderable = true,
            shipByStartDate = clock.currentDateTime().plusDays(10),
        )
        val draftRow = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = draftData,
            rowGroupHasErrors = false,
        )
        val publishedRow = ProductOrOptionDataRow(
            rowNumber = 1,
            productOrOptionData = publishedData,
            rowGroupHasErrors = false,
        )
        val logger = RecordingImportLogger()

        resolver.applyIfNeeded(listOf(draftRow, publishedRow), logger)

        assertThat(draftData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(publishedData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(draftRow to REQUESTED_DRAFT_PAST_SHIP_DATE_WARNING)
        assertThat(logger.rowErrors).isEmpty()
    }
}
