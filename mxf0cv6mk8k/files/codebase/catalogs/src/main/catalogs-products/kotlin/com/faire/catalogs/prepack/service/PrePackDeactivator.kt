@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.prepack.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PrePackDeactivator @Inject constructor(
    private val catalogPrepackSellabilityResolver: CatalogPrepackSellabilityResolver,
) {
    /**
     * Don't call those functions unless you can ensure states will be recomputed.
     */
    fun deactivatePrePacksWithOption(session: WriteSession, productOptionToken: Token<PRODUCT_OPTION>) {
        val prePacks = ProductCollectionQueries.findPrePacksByProductOptionTokens(
            session = session,
            productOptionTokens = listOf(productOptionToken),
            states = listOf(ProductCollection.State.PUBLISHED),
        )
        for (prePack in prePacks) {
            deactivateOrDeletePrePack(session, prePack)
        }
    }

    fun deleteAllPrePacksForProduct(session: WriteSession, dbProduct: DbCatalogProduct) {
        val prePacks = ProductCollectionQueries.findPrePacksByProductTokens(
            session = session,
            productTokens = listOf(dbProduct.token),
            states = PREPACK_STATES_FOR_DELETION,
        )
        for (prePack in prePacks) {
            prePack.modifyState(ProductCollection.State.DELETED)
            session.update(prePack)
        }

        for (option in dbProduct.optionsIncludingDeleted) {
            option.orderability.soldInPrePacks = false
            session.update(option)
        }
    }

    fun deletePrePacksWithOption(session: WriteSession, productOptionToken: Token<PRODUCT_OPTION>) {
        val prePacks = ProductCollectionQueries.findPrePacksByProductOptionTokens(
            session = session,
            productOptionTokens = listOf(productOptionToken),
            states = ProductCollection.State.entries - ProductCollection.State.DELETED,
        )
        for (prePack in prePacks) {
            deactivateOrDeletePrePack(session, prePack, true)
        }
    }

    private fun deactivateOrDeletePrePack(
        session: WriteSession,
        prePack: DbCatalogProductCollection,
        isDelete: Boolean = false,
        shouldUpdateSoldInPrePacksFlag: Boolean = true,
    ) {
        val newState = if (isDelete) ProductCollection.State.DELETED else ProductCollection.State.DRAFT
        prePack.modifyState(newState)
        session.update(prePack)

        if (shouldUpdateSoldInPrePacksFlag) {
            for (dbProductOption in prePack.getActiveItems().map { it.productOption }) {
                updateSoldInPrePacksFlag(session, dbProductOption, prePack.id)
            }
        }
    }

    fun deactivatePrePack(
        session: WriteSession,
        prePack: DbCatalogProductCollection,
        shouldUpdateSoldInPrePacksFlag: Boolean,
    ) {
        deactivateOrDeletePrePack(
            session = session,
            prePack = prePack,
            isDelete = false,
            shouldUpdateSoldInPrePacksFlag = shouldUpdateSoldInPrePacksFlag,
        )
    }

    /**
     * When an option is removed from a collection or a collection is deactivated,
     * update the sold_in_pre_packs based on whether or not this option is still part of any other sellable prepacks
     */
    fun updateSoldInPrePacksFlag(
        session: WriteSession,
        productOption: DbCatalogProductOption,
        removedCollectionId: Id<DbCatalogProductCollection>,
    ) {
        val newSoldInPrePacks = ProductCollectionQueries.findPrePackByOptionTokenCriteria(
            session = session,
            productOptionTokens = listOf(productOption.token),
            states = listOf(ProductCollection.State.PUBLISHED),
        )
            .addNotEq("id", removedCollectionId)
            .list()
            .any { catalogPrepackSellabilityResolver.isSellable(session, it) }

        if (productOption.orderability.soldInPrePacks != newSoldInPrePacks) {
            productOption.orderability.soldInPrePacks = newSoldInPrePacks
            session.update(productOption)
        }
    }

    companion object {
        val PREPACK_STATES_FOR_DELETION = listOf(
            ProductCollection.State.PUBLISHED,
            ProductCollection.State.DRAFT,
            ProductCollection.State.ARCHIVED,
        )
    }
}
