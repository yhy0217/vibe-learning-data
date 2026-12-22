package com.faire.catalogs.products

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.products.service.ProductBatchUpdateFailureClassifier
import com.faire.catalogs.products.service.ProductBatchUpdateFailureClassifier.GeoRestrictionsWriteFailure
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.TransactionException
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateFailureClassifierTest {
    private val productToken = Token.generate<PRODUCT>()
    private val failureMessage = "Could not update product $productToken"
    private val stringTranslator = mockk<StringTranslator>()
    private val classifier = ProductBatchUpdateFailureClassifier(stringTranslator = stringTranslator)

    @Test
    fun `retries a transient failure`() {
        val jobRun = classifier.classify(productToken, TransactionException("Unable to commit against JDBC Connection"))

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(jobRun.message).isEqualTo(failureMessage)
    }

    @Test
    fun `aborts a non-transient failure`() {
        val jobRun = classifier.classify(productToken, IllegalStateException("broken"))

        assertThat(jobRun.state).isEqualTo(RunState.ABORTED)
        assertThat(jobRun.message).isEqualTo(failureMessage)
    }

    @Test
    fun `skips a bad request with its message`() {
        val jobRun = classifier.classify(productToken, badRequest("Description is too long"))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Description is too long")
    }

    @Test
    fun `prefixes a geo rejection with the country availability error marker`() {
        val jobRun = classifier.classify(productToken, GeoRestrictionsWriteFailure(badRequest("Invalid country code")))

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Geo restrictions update failed: Invalid country code")
        }
    }

    @Test
    fun `retains retry behavior and the cause for a transient geo write failure`() {
        val cause = TransactionException("Unable to commit against JDBC Connection")

        val jobRun = classifier.classify(productToken, GeoRestrictionsWriteFailure(cause))

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.RETRY)
            assertThat(message).isEqualTo("Geo restrictions update failed: $failureMessage")
            assertThat(this.cause).isSameAs(cause)
        }
    }

    @Test
    fun `skips a service exception with its localized message`() {
        val exception = object : ServiceException() {
            override val localizedMessage = LocalizedMessage("catalogs.batch_update.invalid_option", "Size")
        }
        every { stringTranslator.get("catalogs.batch_update.invalid_option", "Size") } returns "Size is invalid"

        val jobRun = classifier.classify(productToken, exception)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Size is invalid")
    }
}
