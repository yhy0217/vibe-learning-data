@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.prepack.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.prepack.PrePackUtils
import com.faire.proto.data.ProductCollection
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.hibernate.sql.JoinType
import org.joda.time.DateTime

@Singleton
internal class CatalogsPrePackUtilsDataLoader @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : PrePackUtils.DataLoader {
    override fun findPrepackDataByProductOptionPrimaryKey(
        session: ReadSession,
        products: Collection<PrePackUtils.DataLoader.PrePackUtilsProduct>,
    ): Sequence<PrePackUtils.DataLoader.PrepackData> {
        return queryByIdPrePackData(products, session)
    }

    private fun queryByIdPrePackData(
        products: Collection<PrePackUtils.DataLoader.PrePackUtilsProduct>,
        session: ReadSession,
    ): Sequence<PrePackUtils.DataLoader.PrepackData> {
        if (products.isEmpty()) {
            return sequenceOf()
        }

        val results = getProductOptionsById(products)
        return results.keys.asSequence()
            .filterIsInstance<Id<DbCatalogProductOption>>()
            .chunked(200)
            .flatMap { productOptionIdsChunk ->
                findPrepackDataByProductOptionIds(
                    session = session,
                    productOptionIdsChunk = productOptionIdsChunk,
                )
            }
    }

    private fun findPrepackDataByProductOptionIds(
        session: ReadSession,
        productOptionIdsChunk: Collection<Id<DbCatalogProductOption>>,
    ): List<PrePackUtils.DataLoader.PrepackData> {
        val localeId = localeKeyProvider.get().toLocaleId()

        return session.createYawnProjectedCriteria(DbCatalogProductCollectionTable) { collection ->
            val items = join(collection.items)
            val productOptions = join(items._productOption)
            val localizedData = join(collection.localizedData, JoinType.LEFT_OUTER_JOIN)
            val nameTranslations = join(localizedData.nameTranslation, JoinType.LEFT_OUTER_JOIN)
            val translatedStrings = join(nameTranslations.translatedString, JoinType.LEFT_OUTER_JOIN)

            addIn(productOptions.id, productOptionIdsChunk)
            addEq(collection.state, ProductCollection.State.PUBLISHED)
            addEq(localizedData.localeId, localeId)

            project(
                CatalogsPrePackUtilsDataLoader_PrepackQueryResultProjection.create(
                    collection.token,
                    collection.state,
                    collection.createdAt,
                    collection.updatedAt,
                    translatedStrings.text,
                    collection.name,
                    collection.description,
                    items.quantity,
                    productOptions.token,
                    productOptions.productToken,
                ),
            )
        }.list().map { result ->
            PrePackUtils.DataLoader.PrepackData(
                collectionToken = result.collectionToken,
                collectionState = result.collectionState,
                collectionCreatedAt = result.collectionCreatedAt,
                collectionUpdatedAt = result.collectionUpdatedAt,
                collectionTranslatedName = result.collectionTranslatedName,
                collectionUntranslatedName = result.collectionUntranslatedName,
                collectionDescription = result.collectionDescription,
                itemQuantity = result.itemQuantity,
                itemProductOptionToken = result.itemProductOptionToken,
                itemProductToken = result.itemProductToken,
            )
        }
    }

    @YawnProjection
    data class PrepackQueryResult(
        val collectionToken: Token<TokenType.PREPACK>,
        val collectionState: ProductCollection.State,
        val collectionCreatedAt: DateTime,
        val collectionUpdatedAt: DateTime,
        val collectionTranslatedName: String?,
        val collectionUntranslatedName: String?,
        val collectionDescription: String?,
        val itemQuantity: Long,
        val itemProductOptionToken: Token<TokenType.PRODUCT_OPTION>,
        val itemProductToken: Token<TokenType.PRODUCT>,
    )
}
