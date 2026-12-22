package com.faire.catalogs.products.validation.service

import com.faire.api.BadRequestException
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.product.exceptions.ProductValidationException
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Pairs a validated payload with the full set of validation failures collected during a single validation pass.
 */
internal data class ProductValidationOutcome<T>(
    val value: T,
    val validationResult: ProductValidationResult,
)

/**
 * Aggregated validation failures from a single pass of product and option validators.
 * Preserves encounter order so [throwIfErrors] rethrows the original first failure with remaining failures suppressed.
 */
internal class ProductValidationResult(
    val validationErrors: List<ProductValidationException>,
    val badRequestExceptions: List<BadRequestException>,
    val orderedErrors: List<RuntimeException>,
) {
    val hasErrors: Boolean
        get() = orderedErrors.isNotEmpty()

    fun throwIfErrors() {
        val first = orderedErrors.firstOrNull() ?: return
        orderedErrors.drop(1).forEach(first::addSuppressed)
        throw first
    }

    companion object {
        val EMPTY = ProductValidationResult(
            validationErrors = listOf(),
            badRequestExceptions = listOf(),
            orderedErrors = listOf(),
        )
    }
}

/**
 * Collects intended validation failures ([ProductValidationException] and [BadRequestException]) per check while
 * allowing retryable persistence failures, cancellation, interrupts, and unexpected runtime or JVM errors to propagate.
 */
internal class ProductValidationCollector {
    private val validationErrors = mutableListOf<ProductValidationException>()
    private val badRequestExceptions = mutableListOf<BadRequestException>()
    private val orderedErrors = mutableListOf<RuntimeException>()
    private val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())

    fun collectErrors(block: () -> BrandProductUpdateValidationErrors) {
        try {
            for (error in block()) {
                recordException(error)
            }
        } catch (e: ProductValidationException) {
            recordException(e)
        } catch (e: BadRequestException) {
            recordException(e)
        }
    }

    fun <T> collectValue(block: () -> T): T? {
        return try {
            block()
        } catch (e: ProductValidationException) {
            recordException(e)
            null
        } catch (e: BadRequestException) {
            recordException(e)
            null
        }
    }

    fun addAll(result: ProductValidationResult) {
        for (error in result.orderedErrors) {
            recordException(error)
        }
    }

    fun build(): ProductValidationResult {
        return ProductValidationResult(
            validationErrors = validationErrors.toList(),
            badRequestExceptions = badRequestExceptions.toList(),
            orderedErrors = orderedErrors.toList(),
        )
    }

    private fun recordException(error: Throwable) {
        if (!seen.add(error)) return
        when (error) {
            is ProductValidationException -> {
                validationErrors.add(error)
                orderedErrors.add(error)
            }
            is BadRequestException -> {
                badRequestExceptions.add(error)
                orderedErrors.add(error)
            }
            else -> return
        }
        for (suppressed in error.suppressed) {
            recordException(suppressed)
        }
    }
}
