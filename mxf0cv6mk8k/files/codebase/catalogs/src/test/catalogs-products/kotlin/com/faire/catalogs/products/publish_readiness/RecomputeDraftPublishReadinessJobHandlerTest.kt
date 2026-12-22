package com.faire.catalogs.products.publish_readiness

import com.faire.catalogs.products.publish_readiness.service.DraftPublishReadinessRecorder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.StaleObjectStateException
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import java.sql.SQLException

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class RecomputeDraftPublishReadinessJobHandlerTest {
    private val productToken: Token<PRODUCT> = "p_test".toToken()
    private val recorder: DraftPublishReadinessRecorder = mockk()
    private val handler = RecomputeDraftPublishReadinessJobHandler(recorder)

    @Test
    fun `records the product and finishes`() {
        every { recorder.record(listOf(productToken)) } returns setOf()

        val run = handler.handle(RecomputeDraftPublishReadinessJob(productToken))

        assertThat(run.succeeded).isTrue()
        assertThat(run.retry).isFalse()
    }

    @Test
    fun `retries when the draft's validation failed unexpectedly`() {
        every { recorder.record(listOf(productToken)) } returns setOf(productToken)

        assertThat(handler.handle(RecomputeDraftPublishReadinessJob(productToken)).retry).isTrue()
    }

    @Test
    fun `retries when a concurrent job inserted the same row`() {
        failRecordingWith(primaryKeyViolation())

        assertThat(handler.handle(RecomputeDraftPublishReadinessJob(productToken)).retry).isTrue()
    }

    @Test
    fun `retries when the primary key violation is wrapped`() {
        failRecordingWith(RuntimeException("wrapped", primaryKeyViolation()))

        assertThat(handler.handle(RecomputeDraftPublishReadinessJob(productToken)).retry).isTrue()
    }

    @Test
    fun `retries when a concurrent job updated the same row`() {
        failRecordingWith(StaleObjectStateException("DbCatalogProductPublishReadiness", productToken))

        assertThat(handler.handle(RecomputeDraftPublishReadinessJob(productToken)).retry).isTrue()
    }

    @Test
    fun `rethrows a violation of another constraint`() {
        val otherViolation = ConstraintViolationException("duplicate", SQLException(), "some_other_pkey")
        failRecordingWith(otherViolation)

        assertThatThrownBy { handler.handle(RecomputeDraftPublishReadinessJob(productToken)) }.isSameAs(otherViolation)
    }

    @Test
    fun `rethrows an unrelated exception`() {
        val unrelated = IllegalStateException("unexpected")
        failRecordingWith(unrelated)

        assertThatThrownBy { handler.handle(RecomputeDraftPublishReadinessJob(productToken)) }.isSameAs(unrelated)
    }

    private fun failRecordingWith(exception: Exception) {
        every { recorder.record(listOf(productToken)) } throws exception
    }

    private fun primaryKeyViolation(): ConstraintViolationException =
        ConstraintViolationException("duplicate", SQLException(), "product_publish_readiness_pkey")
}
