package com.faire.catalogs.products.publish_readiness.service

import com.faire.api.BadRequestException
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductValidator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product.CreatedBy.BRAND
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_PORTAL_SEARCH)

private val PRODUCT_EDITOR_PUBLISH = ProductCreationSource(
    createdBy = BRAND,
    createdByUserToken = null,
    createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
)

/**
 * Resolves whether each draft would pass [ProductValidator]'s publish validation if it were published now from the
 * product editor, the strictest brand-facing source: it also requires a product type, which a bulk publish doesn't.
 * Products that aren't drafts are left out of the result. A draft whose validation fails with anything other than a
 * validation error is reported as unresolved, so callers can keep its last known readiness and try again.
 *
 * Like publishing, the attempt also publishes the draft's only non-deleted option, so option checks that skip drafts
 * run. Checks that read the clock, such as a preorder ship date passing, can change a draft's readiness without a
 * write, and its row keeps the old value until the draft next changes.
 *
 * Opens its own transactions, because some validators open theirs, so it must be called outside one. Reads the
 * primary so a refresh right after a draft is edited sees the edit.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessResolver @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productValidator: ProductValidator,
) {
    fun resolve(productTokens: Collection<Token<PRODUCT>>): DraftPublishReadinessResolution {
        if (productTokens.isEmpty()) return DraftPublishReadinessResolution(mapOf(), setOf())

        val publishAttemptByDraftToken = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findDraftsByTokens(session, productTokens).associate { draft ->
                draft.token to wireAdapter.toWire(draft).toBrandProductUpdate().toPublishAttempt()
            }
        }

        val readinessByDraftToken = mutableMapOf<Token<PRODUCT>, Boolean>()
        val unresolvedDraftTokens = mutableSetOf<Token<PRODUCT>>()
        for ((draftToken, publishAttempt) in publishAttemptByDraftToken) {
            try {
                val validationResult = productValidator.validateProductPostUpdateWithResult(
                    product = publishAttempt,
                    productCreationSource = PRODUCT_EDITOR_PUBLISH,
                )
                readinessByDraftToken[draftToken] = !validationResult.hasErrors
            } catch (e: ProductValidationException) {
                readinessByDraftToken[draftToken] = false
            } catch (e: BadRequestException) {
                readinessByDraftToken[draftToken] = false
            } catch (e: Exception) {
                logger.warn(
                    throwable = e,
                    message = "Failed to resolve draft publish readiness",
                    metadata = mapOf("product_token" to draftToken),
                )
                unresolvedDraftTokens += draftToken
            }
        }
        return DraftPublishReadinessResolution(readinessByDraftToken, unresolvedDraftTokens)
    }
}

private fun BrandProductUpdate.toPublishAttempt(): BrandProductUpdate {
    val onlyOption = options.singleOrNull { it.lifecycleState != SOFT_DELETED }
    return copy(
        lifecycleState = PUBLISHED,
        options = options.map { if (it === onlyOption) it.copy(lifecycleState = PUBLISHED) else it },
    )
}

/**
 * @property readinessByDraftToken Readiness of each draft whose validation ran.
 * @property unresolvedDraftTokens Drafts whose validation failed unexpectedly.
 */
internal data class DraftPublishReadinessResolution(
    val readinessByDraftToken: Map<Token<PRODUCT>, Boolean>,
    val unresolvedDraftTokens: Set<Token<PRODUCT>>,
)
