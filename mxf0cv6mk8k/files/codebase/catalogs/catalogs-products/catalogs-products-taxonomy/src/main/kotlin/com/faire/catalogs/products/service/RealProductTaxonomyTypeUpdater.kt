package com.faire.catalogs.products.service

import com.faire.catalogs.category.service.CatalogsCategoryMatcher
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbProductReference.Companion.toProductReference
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSource
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSourceTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType.Companion.asServiceEntity
import com.faire.catalogs.products.ProductTaxonomyChangeEvent
import com.faire.catalogs.products.service.LinkProductCategoryTreeNodeHelper
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyTypeUpdater
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.Product.NonReturnableReason.CBD
import com.faire.proto.data.Product.NonReturnableReason.FACE_MASK
import com.faire.proto.data.ProductTaxonomyTypeSource
import com.faire.settings.ReturnOrderSetting
import com.faire.settings.Settings
import com.faire.taxonomy.DbTaxonomyTypeReference
import com.faire.taxonomy.TaxonomyCoreSettings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class RealProductTaxonomyTypeUpdater @Inject constructor(
    private val dbProductTaxonomyTypeSourceFactory: DbCatalogProductTaxonomyTypeSource.Factory,
    private val settings: Settings,
    private val categoryMatcher: CatalogsCategoryMatcher,
    private val linkProductCategoryTreeNodeHelper: LinkProductCategoryTreeNodeHelper,
    private val productFetcher: CatalogProductFetcher,
    private val eventPublisher: EventPublisher,
) : ProductTaxonomyTypeUpdater {
    override fun updateTaxonomyType(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        newTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
    ) {
        val dbProduct = ProductQueries.findByToken(session, productToken)
        val dbTaxonomyLinkedCategoryTreeNodes = getCategoryTreeNodesForTaxonomyType(session, newTaxonomyTypeToken)
        resetCategoryTreeNodeProductLinks(session, dbProduct, newTaxonomyTypeToken, dbTaxonomyLinkedCategoryTreeNodes)

        val faceMaskTypes = settings.get(TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_FACE_MASKS)
        val cbdTypes = settings.get(TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_CBD)

        val currentReason = dbProduct.nonReturnableReason
        val newReason = when {
            newTaxonomyTypeToken in faceMaskTypes && currentReason == null -> FACE_MASK
            newTaxonomyTypeToken in cbdTypes && currentReason == null -> CBD
            else -> currentReason
        }

        val newDbTaxonomyType = newTaxonomyTypeToken?.let { getTaxonomyType(session, newTaxonomyTypeToken) }
        val nonResellableReason = getNonResellableReason(
            categoryPathIdentifiers = dbTaxonomyLinkedCategoryTreeNodes.mapToSet { it.pathIdentifier },
        )

        maybeUpdateProductFeedback(
            session = session,
            brandToken = dbProduct.brandToken,
            productToken = dbProduct.token,
            oldTaxonomyTypeToken = dbProduct.taxonomyTypeToken,
            newTaxonomyTypeToken = newTaxonomyTypeToken,
            taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
        )

        updateProductTaxonomyTypeAndNonReturnableReason(
            session = session,
            dbProduct = dbProduct,
            newDbTaxonomyType = newDbTaxonomyType,
            newReason = newReason,
            nonResellableReason = nonResellableReason,
        )

        // Update product taxonomy type status when a product's tt is updated
        if (taxonomyTypeSourceStatus != null) {
            updateTaxonomyTypeSourceStatus(session, dbProduct, taxonomyTypeSourceStatus)
        }
    }

    private fun getTaxonomyType(
        session: WriteSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): DbTaxonomyTypeReference {
        return TaxonomyTypeQueries.findByToken(session, taxonomyTypeToken)
    }

    private fun getCategoryTreeNodesForTaxonomyType(
        session: WriteSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    ): List<DbCatalogCategoryTreeNode> {
        return taxonomyTypeToken
            ?.let { CatalogCategoryQueries.getCategoryTreeNodesForTaxonomyType(session, it) }
            .orEmpty()
    }

    private fun updateProductTaxonomyTypeAndNonReturnableReason(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        newDbTaxonomyType: DbTaxonomyTypeReference?,
        newReason: Product.NonReturnableReason?,
        nonResellableReason: Product.NonResellableReason?,
    ) {
        dbProduct.updateTaxonomyTypeAndNonReturnableReason(
            session = session,
            dbTaxonomyType = newDbTaxonomyType?.asServiceEntity(),
            nonReturnableReason = newReason,
            nonResellableReason = nonResellableReason,
        )
    }

    private fun singleTaxonomyTypeSourceForProductOrNull(
        session: WriteSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductTaxonomyTypeSource? {
        return session.createYawnCriteria(
            DbCatalogProductTaxonomyTypeSourceTable,
        ) { taxonomyTypeSource ->
            addEq(taxonomyTypeSource.productToken, productToken)
        }.uniqueResult()
    }

    private fun getNonResellableReason(categoryPathIdentifiers: Set<String>): Product.NonResellableReason? {
        val matchingSettings = categoryMatcher.pathIdentifierMatchedCategorySettings(
            categoryPathIdentifiers,
            listOf(ReturnOrderSetting.NON_RESELLABLE_FOOD_PATH_IDENTIFIERS),
        )

        return if (ReturnOrderSetting.NON_RESELLABLE_FOOD_PATH_IDENTIFIERS in matchingSettings) {
            Product.NonResellableReason.FOOD_DRINK
        } else {
            null
        }
    }

    private fun maybeUpdateProductFeedback(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        oldTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        newTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
    ) {
        publishTaxonomyTypeChangeEvent(
            brandToken = brandToken,
            productToken = productToken,
            oldTaxonomyTypeToken = oldTaxonomyTypeToken,
            newTaxonomyTypeToken = newTaxonomyTypeToken,
            taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
        )
    }

    /**
     * This method is used to publish taxonomy type change event for the product. We should call it inside the same
     * transaction where we update the product taxonomy type, to ensure that the event is published only if the update
     * is successful.
     */
    private fun publishTaxonomyTypeChangeEvent(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        oldTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        newTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
    ) {
        eventPublisher.publish(
            ProductTaxonomyChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                oldTaxonomyTypeToken = oldTaxonomyTypeToken,
                newTaxonomyTypeToken = newTaxonomyTypeToken,
                taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
            ),
        )
    }

    private fun updateTaxonomyTypeSourceStatus(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status,
    ) {
        val dbTaxonomyTypeSource = singleTaxonomyTypeSourceForProductOrNull(session, dbProduct.token)

        if (dbTaxonomyTypeSource == null && dbProduct.taxonomyTypeToken != null) {
            dbProductTaxonomyTypeSourceFactory.create(
                session = session,
                product = productFetcher.reference(session, dbProduct),
                status = taxonomyTypeSourceStatus,
            )
        } else if (dbTaxonomyTypeSource != null) {
            dbTaxonomyTypeSource.status = taxonomyTypeSourceStatus
            session.update(dbTaxonomyTypeSource)
        }
    }

    override fun createOrUpdateCategoryTreeNodeProducts(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    ) {
        resetCategoryTreeNodeProductLinks(
            session = session,
            dbProduct = ProductQueries.findByToken(session, productToken),
            taxonomyTypeToken = taxonomyTypeToken,
            dbTaxonomyLinkedCategoryTreeNodes = getCategoryTreeNodesForTaxonomyType(session, taxonomyTypeToken),
        )
    }

    /** Links [dbProduct] to every node in [dbTaxonomyLinkedCategoryTreeNodes] and unlinks it from all other nodes. */
    private fun resetCategoryTreeNodeProductLinks(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        dbTaxonomyLinkedCategoryTreeNodes: List<DbCatalogCategoryTreeNode>,
    ) {
        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinksInSession(
            session = session,
            product = dbProduct.toProductReference(),
            taxonomyTypeToken = taxonomyTypeToken,
            dbTaxonomyLinkedCategoryTreeNodes = dbTaxonomyLinkedCategoryTreeNodes,
            categoryTreeNodeTokens = dbTaxonomyLinkedCategoryTreeNodes.mapToSet { it.token },
        )
    }
}
