// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.tax.TaxonomyTypeAvalaraTaxCodeEvent
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.taxes.ProductTaxCodeCacheInvalidator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BackendTaxonomyTypeAvalaraTaxCodeEventConsumer @Inject constructor(
    private val productTaxCodeCacheInvalidator: ProductTaxCodeCacheInvalidator,
) :
    ReplicatedEntityEventConsumer<DbBackendTaxonomyTypeAvalaraTaxCode, TaxonomyTypeAvalaraTaxCodeEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyTypeAvalaraTaxCodeEvent,
    ): DbBackendTaxonomyTypeAvalaraTaxCode? {
        return BackendTaxonomyTypeAvalaraTaxCodeQueries.singleOrNullByTaxonomyTypeToken(
            session = session,
            taxonomyTypeToken = event.taxonomyTypeToken,
        )
    }

    override fun syncDbEntities(
        session: WriteSession,
        dbEntity: DbBackendTaxonomyTypeAvalaraTaxCode,
        event: TaxonomyTypeAvalaraTaxCodeEvent,
        isUpdate: Boolean,
    ) {
        super.syncDbEntities(session, dbEntity, event, isUpdate)
        val taxonomyTypeToken = event.taxonomyTypeToken
        val optionsUsingTaxonomyType = ProductOptionQueries.findProductOptionTokensByTaxonomyTypeTokens(
            session,
            setOf(taxonomyTypeToken),
        )
        session.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            productTaxCodeCacheInvalidator.invalidateTaxonomyTypes(setOf(taxonomyTypeToken))
            productTaxCodeCacheInvalidator.invalidateProductOptions(optionsUsingTaxonomyType)
        }
    }
}
