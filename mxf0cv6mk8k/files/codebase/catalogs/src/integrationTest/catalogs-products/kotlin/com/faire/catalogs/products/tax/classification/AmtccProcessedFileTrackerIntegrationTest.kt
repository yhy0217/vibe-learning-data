package com.faire.catalogs.products.tax.classification

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isPersistenceException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.tax.classification.service.AmtccProcessedFileTracker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class AmtccProcessedFileTrackerIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var tracker: AmtccProcessedFileTracker

    @Test
    fun `isProcessed returns false for an unseen filename`() {
        assertThat(tracker.isProcessed("never-seen.csv")).isFalse()
    }

    @Test
    fun `markProcessed makes the filename visible to isProcessed`() {
        tracker.markProcessed("results-2026-05-07.csv")

        assertThat(tracker.isProcessed("results-2026-05-07.csv")).isTrue()
        assertThat(tracker.isProcessed("a-different-file.csv")).isFalse()
    }

    @Test
    fun `marking the same filename twice violates the unique index`() {
        tracker.markProcessed("dup.csv")

        assertThatThrownBy { tracker.markProcessed("dup.csv") }
            .isPersistenceException()
            .hasCauseInstanceOf<ConstraintViolationException>()
    }
}
