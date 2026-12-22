package com.faire.carts.persistence

import com.faire.carts.v2.CartPrepackStructure
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.core.common.NeverNotify
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.ProductCollection
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.CART)

@TagProductArea(ProductArea.CART)
@NeverNotify
internal class ProductPrepackFlattenedBackfill @Inject constructor(
    private val dbProductPrepackFlattenedFactory: DbProductPrepackFlattened.Factory,
) : YawnExposedEntityParametrizedBackfill<DbProductCollection, PREPACK, ProductPrepackFlattenedBackfill.Parameters>() {
    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbProductCollection, *> {
        return session.createYawnCriteria(DbProductCollectionTable) { productCollections ->
            addEq(productCollections.type, ProductCollection.Type.PREPACK)
            if (!parameters.includeAllPrepacks) {
                val prepackTokensInCarts = createProjectedSubQuery(DbCartItemTable.forSubQuery()) { cartItems ->
                    val cartItemPrepacks = join(cartItems.productCollection)
                    addEq(cartItems.hasPositiveQuantity, true)
                    project(cartItemPrepacks.token)
                }.distinct()
                addIn(productCollections.token, prepackTokensInCarts)
            }
            if (parameters.productCollectionTokensString.isNotBlank()) {
                addIn(productCollections.token, parameters.productCollectionTokens)
            }
        }
    }

    override fun backfill(session: WriteSession, entity: DbProductCollection, dryRun: Boolean) {
        val alreadyStored = session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
            addEq(productCollections.token, entity.token)
        }.uniqueResult() != null
        if (alreadyStored) return

        val items = entity.getAllItems()
        val productOptionsByToken = ProductOptionQueries.findByTokens(session, items.mapNotNull { it.productOptionToken })
            .associateBy { it.token }
        val (replicatedItems, unreplicatedItems) = items.partition { it.productOptionToken in productOptionsByToken }
        for (item in unreplicatedItems) {
            logger.warn(
                "Skipping prepack member: product option not replicated",
                CustomLogDetails.metadata("prepackToken" to entity.token.id, "prepackItemToken" to item.token.id),
            )
        }
        val orderedMembers = replicatedItems
            .map { item -> item to productOptionsByToken.getValue(checkNotNull(item.productOptionToken)) }
            .sortedBy { (_, productOption) -> productOption.isDeleted }
        val brandToken = orderedMembers.firstOrNull()?.second?.brandToken
        if (brandToken == null) {
            logger.warn(
                "Skipping prepack: no replicated members to take a brand from",
                CustomLogDetails.metadata("prepackToken" to entity.token.id),
            )
            return
        }
        val structure = CartPrepackStructure(
            token = entity.token,
            brandToken = brandToken,
            state = entity.state,
            prepackStructure = entity.description,
            hasPreorders = null,
            items = orderedMembers.map { (item, productOption) ->
                CartPrepackStructure.Item(
                    token = item.token,
                    productOptionToken = productOption.token,
                    productToken = productOption.productToken,
                    quantityPerPack = item.quantity,
                )
            },
        )
        if (dryRun) {
            logger.info("Would store flattened prepack ${entity.token} with ${structure.items.size} members")
            return
        }

        dbProductPrepackFlattenedFactory.create(session, structure)
    }

    internal data class Parameters(
        val includeAllPrepacks: Boolean = false,
        val productCollectionTokensString: String = "",
    ) {
        val productCollectionTokens: Set<Token<PREPACK>> = productCollectionTokensString.splitToTokens()

        init {
            require(productCollectionTokensString.isBlank() || productCollectionTokens.isNotEmpty()) {
                "productCollectionTokensString has no valid prepack tokens: $productCollectionTokensString"
            }
        }
    }
}
