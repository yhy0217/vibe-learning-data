package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.ReadSession
import com.faire.product.ApparelCollectionsSetting.APPAREL_COLLECTIONS_MAX_PUBLISHED_COLLECTIONS
import com.faire.product.RestrictedAlcoholTaxonomyTypeFetcher
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealBrandPublishedProductBasedCollectionAccessor @Inject constructor(
    private val settings: Settings,
    private val restrictedAlcoholTaxonomyTypeFetcher: RestrictedAlcoholTaxonomyTypeFetcher,
    private val productBasedCollectionLock: ProductBasedCollectionLock,
) : BrandPublishedProductBasedCollectionAccessor {
    override fun getBrandPublishedProductBasedCollections(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbProductBasedCollection> {
        val dbCollections = ProductBasedCollectionQueries.findByBrandTokenAndTypeAndStates(
            session = session,
            brandToken = brandToken,
            type = COLLECTION,
            states = listOf(PUBLISHED),
        )

        return filterDbCollections(
            session = session,
            brandToken = brandToken,
            dbCollections = dbCollections,
        )
    }

    override fun <T> acquireProductBasedCollectionLockAndRun(
        brandToken: Token<BRAND>,
        transactionFunction: () -> T,
    ): T = productBasedCollectionLock.acquireLockAndRun(
        brandToken = brandToken,
        transactionFunction = transactionFunction,
    )

    private fun filterDbCollections(
        session: ReadSession,
        brandToken: Token<BRAND>,
        dbCollections: List<DbProductBasedCollection>,
    ): List<DbProductBasedCollection> {
        val maxProductBasedCollections =
            settings.get(APPAREL_COLLECTIONS_MAX_PUBLISHED_COLLECTIONS)
        val restrictedTaxonomyTypes = restrictedAlcoholTaxonomyTypeFetcher.getRestrictedTaxonomyTypesForSession(
            brandToken,
        )

        val nonEmptyCollections = dbCollections.filter { it.getActiveItems().isNotEmpty() }
        return nonEmptyCollections
            .take(maxProductBasedCollections)
            .filterNot {
                isFullyAlcoholRestricted(session, it.getActiveItems(), restrictedTaxonomyTypes)
            }
    }

    private fun isFullyAlcoholRestricted(
        session: ReadSession,
        items: List<DbProductBasedCollectionItem>,
        restrictedTaxonomyTypes: Set<Token<TAXONOMY_TYPE>>,
    ): Boolean {
        if (items.isEmpty()) {
            return false
        }

        return items.none { it.product.taxonomyType?.token !in restrictedTaxonomyTypes }
    }
}
