package com.faire.catalogs.products

import com.faire.catalogs.products.jobs.UpdateProductVariationAttributeValuesJob
import com.faire.catalogs.products.service.UpdateProductVariationAttributeValuesHelper
import com.faire.common.Token
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.exception.LockAcquisitionException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.sql.SQLException
import javax.persistence.OptimisticLockException

@TagProductArea(ProductArea.TAXONOMY)
internal class UpdateProductVariationAttributeValuesJobHandlerTest {

    private val mockHelper: UpdateProductVariationAttributeValuesHelper = mockk()
    private val handler = UpdateProductVariationAttributeValuesJobHandler(mockHelper)

    private val testJob = UpdateProductVariationAttributeValuesJob(
        productToken = Token.generate(),
        brandToken = Token.generate(),
        attributeSetVersion = 1L,
        localeKey = LocaleKey.ENGLISH,
    )

    @Test
    fun `returns done when helper succeeds`() {
        every { mockHelper.updateProductVariationAttributeValues(any(), any()) } returns Unit

        val result = handler.handle(testJob)

        assertThat(result).isEqualTo(JobRun.done())
    }

    @Test
    fun `skips job when IllegalStateException is thrown for version mismatch`() {
        every { mockHelper.updateProductVariationAttributeValues(any(), any()) } throws
            IllegalStateException("Product variation attribute values have been updated")

        val result = handler.handle(testJob)

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).contains("Product variation attribute values have been updated")
    }

    @Test
    fun `skips job when OptimisticLockException is thrown`() {
        every { mockHelper.updateProductVariationAttributeValues(any(), any()) } throws
            OptimisticLockException("Version mismatch")

        val result = handler.handle(testJob)

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).contains("Optimistic lock version mismatch")
    }

    @Test
    fun `skips job when LockAcquisitionException is thrown for db contention`() {
        val sqlException = SQLException("serialization failure", "40001")
        every { mockHelper.updateProductVariationAttributeValues(any(), any()) } throws
            LockAcquisitionException("Could not acquire lock", sqlException)

        val result = handler.handle(testJob)

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).contains("Database contention on lock row")
    }

    @Test
    fun `rethrows non-contention exceptions`() {
        val unexpectedException = RuntimeException("Unexpected error")
        every { mockHelper.updateProductVariationAttributeValues(any(), any()) } throws unexpectedException

        assertThrows<RuntimeException> {
            handler.handle(testJob)
        }
    }
}
