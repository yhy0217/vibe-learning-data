package com.faire.catalogs.products.validation

import com.faire.api.ApiException
import com.faire.api.BadRequestException
import com.faire.api.isBadRequest
import com.faire.api.isIllegalStateException
import com.faire.api.isInstanceOf
import com.faire.api.isUnavailable
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ProductValidationCollector
import com.faire.catalogs.products.validation.service.ProductValidationResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INCORRECT_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_IS_NON_POSITIVE
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.CancellationException

private const val INVALID_PRICE_MESSAGE = "must specify wholesalePrice and retailPrice together"
private const val INVALID_ATTRIBUTE_MESSAGE = "Attributes must have attribute tokens."
private const val VALID_VALUE = "valid"

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductValidationCollectorTest {

    @Test
    fun `collects returned and thrown validation failures and rethrows original first with rest suppressed`() {
        val firstError = ProductValidationException(type = NAME_IS_MISSING)
        val secondError = ApiException.badRequest(INVALID_ATTRIBUTE_MESSAGE)
        val thirdError = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val collector = ProductValidationCollector()

        val validValue = collector.collectValue { VALID_VALUE }
        collector.collectErrors { BrandProductUpdateValidationErrors(listOf(firstError)) }
        collector.collectErrors { throw secondError }
        val failedValue: String? = collector.collectValue { throw thirdError }
        val result = collector.build()

        assertThat(validValue).isEqualTo(VALID_VALUE)
        assertThat(failedValue).isNull()
        with(result) {
            assertThat(hasErrors).isTrue()
            assertThat(validationErrors).containsExactly(firstError, thirdError)
            assertThat(badRequestExceptions).containsExactly(secondError)
            assertThat(orderedErrors).containsExactly(firstError, secondError, thirdError)
        }

        assertThatThrownBy { result.throwIfErrors() }
            .isSameAs(firstError)
            .satisfies({ thrown ->
                assertThat(thrown.suppressed).containsExactly(secondError, thirdError)
            })
    }

    @Test
    fun `preserves BadRequestException as first error and reports hasErrors true when no ProductValidationException exists`() {
        val badRequest = ApiException.badRequest(INVALID_PRICE_MESSAGE)
        val collector = ProductValidationCollector()

        collector.collectValue { throw badRequest }
        val result = collector.build()

        with(result) {
            assertThat(hasErrors).isTrue()
            assertThat(validationErrors).isEmpty()
            assertThat(badRequestExceptions).containsExactly(badRequest)
        }
        assertThatThrownBy { result.throwIfErrors() }
            .isSameAs(badRequest)
            .isBadRequest(INVALID_PRICE_MESSAGE)
    }

    @Test
    fun `deduplicates repeated exception instances and flattens pre-suppressed errors`() {
        val firstError = ProductValidationException(type = NAME_IS_MISSING)
        val preSuppressed = ProductValidationException(type = RETAIL_PRICE_IS_NON_POSITIVE)
        firstError.addSuppressed(preSuppressed)
        val nestedError = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val nestedSuppressed = ApiException.badRequest(INVALID_PRICE_MESSAGE)
        nestedError.addSuppressed(nestedSuppressed)

        val collector = ProductValidationCollector()
        collector.collectErrors { throw firstError }
        collector.collectErrors { BrandProductUpdateValidationErrors(listOf(firstError, preSuppressed)) }
        collector.collectErrors { throw nestedError }
        val result = collector.build()

        with(result) {
            assertThat(validationErrors).containsExactly(firstError, preSuppressed, nestedError)
            assertThat(badRequestExceptions).containsExactly(nestedSuppressed)
            assertThat(orderedErrors).containsExactly(firstError, preSuppressed, nestedError, nestedSuppressed)
        }
    }

    @Test
    fun `does not throw when collector is empty`() {
        val result = ProductValidationResult.EMPTY

        assertThat(result.hasErrors).isFalse()
        result.throwIfErrors()
    }

    @Test
    fun `propagates InterruptedException immediately`() {
        val collector = ProductValidationCollector()

        assertThatThrownBy {
            collector.collectErrors { throw InterruptedException("interrupted") }
        }.isInstanceOf<InterruptedException>()
    }

    @Test
    fun `propagates CancellationException immediately`() {
        val collector = ProductValidationCollector()

        assertThatThrownBy {
            collector.collectValue { throw CancellationException("cancelled") }
        }.isInstanceOf<CancellationException>()
    }

    @Test
    fun `propagates retryable or unexpected runtime exceptions and non-bad-request ApiExceptions`() {
        val collector = ProductValidationCollector()

        assertThatThrownBy {
            collector.collectErrors { throw IllegalStateException("transient db failure") }
        }.isIllegalStateException("transient db failure")

        assertThatThrownBy {
            collector.collectValue {
                throw ApiException.serviceUnavailable("upstream down")
            }
        }.isUnavailable("upstream down")

        assertThatThrownBy {
            collector.collectErrors { throw AssertionError("fatal error") }
        }.isInstanceOf<AssertionError>()
    }

    @Test
    fun `preserves distinct BadRequestException instances with identical error payloads`() {
        val firstBadRequest: BadRequestException = ApiException.badRequest(INVALID_PRICE_MESSAGE)
        val secondBadRequest: BadRequestException = ApiException.badRequest(INVALID_PRICE_MESSAGE)
        val collector = ProductValidationCollector()

        collector.collectValue { throw firstBadRequest }
        collector.collectValue { throw secondBadRequest }
        val result = collector.build()

        assertThat(result.badRequestExceptions).hasSize(2)
        assertThatThrownBy { result.throwIfErrors() }
            .isSameAs(firstBadRequest)
            .satisfies({ thrown ->
                assertThat(thrown.suppressed).containsExactly(secondBadRequest)
            })
    }

    @Test
    fun `addAll merges child validation result preserving order and deduplicating shared instances`() {
        val sharedError = ProductValidationException(type = NAME_IS_MISSING)
        val childValidationError = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val childBadRequest = ApiException.badRequest(INVALID_PRICE_MESSAGE)

        val childCollector = ProductValidationCollector()
        childCollector.collectErrors { BrandProductUpdateValidationErrors(listOf(sharedError, childValidationError)) }
        childCollector.collectValue { throw childBadRequest }

        val parentCollector = ProductValidationCollector()
        parentCollector.collectErrors { BrandProductUpdateValidationErrors(listOf(sharedError)) }
        parentCollector.addAll(childCollector.build())
        val merged = parentCollector.build()

        with(merged) {
            assertThat(validationErrors).containsExactly(sharedError, childValidationError)
            assertThat(badRequestExceptions).containsExactly(childBadRequest)
            assertThat(orderedErrors).containsExactly(sharedError, childValidationError, childBadRequest)
        }
    }
}
