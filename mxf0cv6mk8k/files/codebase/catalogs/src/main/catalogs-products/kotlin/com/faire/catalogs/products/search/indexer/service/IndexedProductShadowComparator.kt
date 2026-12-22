package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Every [IndexedProduct] field, paired with an accessor, used only to report which fields diverged on a
 * mismatch. The match verdict itself is full normalized equality (see [compare]), so a field missing here
 * weakens diagnostics but cannot cause a false match. Listed explicitly rather than via reflection because
 * [IndexedProduct] is frozen while this temporary comparator is in use.
 */
private val FIELD_ACCESSORS: List<Pair<String, (IndexedProduct) -> Any?>> = listOf(
    "token" to { it.token },
    "lifecycleState" to { it.lifecycleState },
    "state" to { it.state },
    "brandToken" to { it.brandToken },
    "webBridgeImportJobToken" to { it.webBridgeImportJobToken },
    "productCreatedAt" to { it.productCreatedAt },
    "productUpdatedAt" to { it.productUpdatedAt },
    "expectedShipDate" to { it.expectedShipDate },
    "name" to { it.name },
    "taxonomyTypeToken" to { it.taxonomyTypeToken },
    "brandProductTags" to { it.brandProductTags },
    "totalOnHandQuantity" to { it.totalOnHandQuantity },
    "inventoryStatus" to { it.inventoryStatus },
    "isSellingFast" to { it.isSellingFast },
    "isDormant" to { it.isDormant },
    "isReadyToPublish" to { it.isReadyToPublish },
    "makerRelativePosition" to { it.makerRelativePosition },
    "totalAvailableQuantity" to { it.totalAvailableQuantity },
    "listingQualityIssues" to { it.listingQualityIssues },
    "listingQualityRecommendations" to { it.listingQualityRecommendations },
    "backorderable" to { it.backorderable },
    "preorderable" to { it.preorderable },
    "hasPreorderOption" to { it.hasPreorderOption },
    "allowSalesWhenOutOfStock" to { it.allowSalesWhenOutOfStock },
    "isBrandBestseller" to { it.isBrandBestseller },
    "perStyleMinOrderQuantityV2" to { it.perStyleMinOrderQuantityV2 },
    "hasActiveCustomizations" to { it.hasActiveCustomizations },
    "productBasedCollectionTokens" to { it.productBasedCollectionTokens },
    "options" to { it.options },
)

/**
 * Outcome of comparing the new build-from-proto pipeline document against the calculator document.
 *
 * @property matched whether the two documents are equal after normalization.
 * @property differingFields the [IndexedProduct] field names that differ; empty when [matched] is true. Used for
 *   diagnostics only — never as a metric label, since field-set combinations would explode cardinality.
 */
internal data class IndexedProductComparison(
    val matched: Boolean,
    val differingFields: List<String>,
)

/**
 * Compares an [IndexedProduct] built by the new pipeline against one produced by the legacy calculators.
 *
 * Comparison is order-insensitive for list-valued fields: the calculators and the builder derive collections
 * from different sources (options from `product.options` vs `getNonDeletedOptions()`, tags/issues
 * from separate queries), so ordering carries no meaning in the index and must be normalized away before
 * comparing — otherwise equal documents would report spurious mismatches.
 *
 * This is temporary shadow-rollout scaffolding, removed at cutover once the create/update path indexes directly
 * from the build-from-proto document. [IndexedProduct] is intentionally frozen for the duration of that rollout,
 * so the explicit field-by-field comparison below does not churn and is cheaper to maintain than pulling in a
 * generic reflection- or proto-based differ for code with a deliberately short lifespan.
 *
 * Pure and side-effect free (no metrics, no logging) so it is directly unit-testable; the caller records the
 * result and logs [IndexedProductComparison.differingFields].
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductShadowComparator @Inject constructor() {
    fun compare(
        calculatorDocument: IndexedProduct,
        newPipelineDocument: IndexedProduct,
    ): IndexedProductComparison {
        val calculator = calculatorDocument.normalizedForComparison()
        val newPipeline = newPipelineDocument.normalizedForComparison()

        val differingFields = FIELD_ACCESSORS
            .filter { (_, accessor) -> accessor(calculator) != accessor(newPipeline) }
            .map { (name, _) -> name }

        // The match verdict is full normalized equality, not FIELD_ACCESSORS: a field added to IndexedProduct but
        // missed in FIELD_ACCESSORS can then only leave the diagnostic field list incomplete — it can never
        // produce a false MATCH, which is the one outcome that would invalidate the cutover decision.
        return IndexedProductComparison(matched = calculator == newPipeline, differingFields = differingFields)
    }
}

private fun IndexedProduct.normalizedForComparison(): IndexedProduct {
    return copy(
        brandProductTags = brandProductTags.sorted(),
        listingQualityIssues = listingQualityIssues.sortedBy { it.name },
        listingQualityRecommendations = listingQualityRecommendations.sortedBy { it.name },
        productBasedCollectionTokens = productBasedCollectionTokens?.sorted(),
        options = options.sortedBy { it.token },
    )
}
