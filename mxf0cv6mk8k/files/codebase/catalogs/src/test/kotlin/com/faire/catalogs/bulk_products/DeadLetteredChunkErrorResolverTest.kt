package com.faire.catalogs.bulk_products

import com.faire.api.ApiException
import com.faire.api.RuntimeTimeoutException
import com.faire.catalogs.bulk_products.service.DeadLetteredChunkErrorResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.IOException

private const val GENERIC_ERROR_KEY = "xlsx_bulk_uploader.error.generic_product_error"
private const val TIMEOUT_ERROR_KEY = "xlsx_bulk_uploader.error.timeout_product_error"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class DeadLetteredChunkErrorResolverTest {

    @Test
    fun `deadline spent before the outgoing call resolves to the timeout error`() {
        val cause = RuntimeTimeoutException(
            "Not starting outgoing HTTP request, request deadline is already or almost exceeded",
        )

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(TIMEOUT_ERROR_KEY)
    }

    @Test
    fun `site overloaded response resolves to the timeout error`() {
        val cause = ApiException.siteIsOverloaded("Timeout")

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(TIMEOUT_ERROR_KEY)
    }

    @Test
    fun `canceled call resolves to the timeout error`() {
        val cause = IOException("Canceled")

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(TIMEOUT_ERROR_KEY)
    }

    @Test
    fun `canceled call nested in the cause chain resolves to the timeout error`() {
        val cause = IllegalStateException("Could not process chunk", RuntimeException(IOException("Canceled")))

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(TIMEOUT_ERROR_KEY)
    }

    @Test
    fun `api exception reporting a timeout under another status resolves to the timeout error`() {
        val cause = ApiException.serverError("Timeout")

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(TIMEOUT_ERROR_KEY)
    }

    @Test
    fun `messages are matched case-insensitively and ignore surrounding whitespace`() {
        val cause = IOException(" canceled ")

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(TIMEOUT_ERROR_KEY)
    }

    @Test
    fun `io exception that was not canceled resolves to the generic error`() {
        val cause = IOException("unexpected end of stream")

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(GENERIC_ERROR_KEY)
    }

    @Test
    fun `api exception with another message and status resolves to the generic error`() {
        val cause = ApiException.serverError("Something else went wrong")

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(GENERIC_ERROR_KEY)
    }

    @Test
    fun `unrelated exception mentioning a timeout resolves to the generic error`() {
        val cause = IllegalStateException("Timeout")

        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(cause)

        assertThat(key).isEqualTo(GENERIC_ERROR_KEY)
    }

    @Test
    fun `missing cause resolves to the generic error`() {
        val key = DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(null)

        assertThat(key).isEqualTo(GENERIC_ERROR_KEY)
    }
}
