package com.faire.carts.persistence

import com.faire.carts.CartItemCustomizationKey
import com.faire.carts.ItemCustomizationData
import com.faire.carts.ItemCustomizationDataProjection
import com.faire.carts.issues.toCartItemCustomizationKey
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ItemCustomization
import com.faire.yawn.project.YawnProjection

internal object ItemCustomizationQueries : EntityWithTokenQueries<DbItemCustomization, ITEM_CUSTOMIZATION>(
    DbItemCustomization::class.java,
) {

    fun findCustomizedCartItemTokens(
        session: ReadSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Set<Token<CART_ITEM>> {
        return cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbItemCustomizationTable) { customizations ->
                addIn(customizations.cartItemToken, chunk)
                project(addIsNotNull(customizations.cartItemToken))
            }.distinct().list()
        }
    }

    fun findKeysByCartItemTokens(
        session: ReadSession,
        cartItemTokens: Set<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, List<CartItemCustomizationKey>> {
        val result = session.createYawnCriteria(DbItemCustomizationTable) { customizations ->
            addIn(customizations.cartItem, cartItemTokens)
        }
            .list()
            .groupBy { it.cartItem!!.token }

        return result.mapValues { entry ->
            entry.value.map { it.toCartItemCustomizationKey() }
        }
    }

    fun findSavedFileTokens(
        session: ReadSession,
        cartToken: Token<CART>,
        customizationTokens: Collection<Token<ITEM_CUSTOMIZATION>>,
    ): Map<Token<ITEM_CUSTOMIZATION>, Token<IMAGE>> {
        if (customizationTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbItemCustomizationTable) { customizations ->
            addEq(customizations.cart.foreignKey, cartToken)
            addIn(customizations.token, customizationTokens)
            project(
                SavedFileTokenRowProjection.create(
                    customizationToken = customizations.token,
                    fileToken = addIsNotNull(customizations.fileToken),
                ),
            )
        }.list().associate { it.customizationToken to it.fileToken }
    }

    fun findDataByCartItemTokens(
        session: ReadSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, List<ItemCustomizationData>> {
        return session.createYawnProjectedCriteria(DbItemCustomizationTable) { customizations ->
            addIn(customizations.cartItem, cartItemTokens)
            project(
                ItemCustomizationDataProjection.create(
                    token = customizations.token,
                    cartItemToken = customizations.cartItemToken,
                    productCustomizationToken = customizations.productCustomizationToken,
                    type = customizations.type,
                    value = customizations.value,
                    additionalChargeAmountCents = customizations.additionalChargeAmountCents,
                    currency = customizations.currency,
                    fileToken = customizations.fileToken,
                    allowedValueToken = customizations.allowedValueToken,
                    productCustomizationContentHash = customizations.productCustomizationContentHash,
                ),
            )
        }.list().groupBy { it.cartItemToken!! }
    }

    fun findWiredByCartItemTokens(
        session: ReadSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, List<ItemCustomization>> {
        return findDataByCartItemTokens(session, cartItemTokens)
            .mapValues { (_, customizationsData) -> customizationsData.map { it.toItemCustomization() } }
    }
}

@YawnProjection
internal data class SavedFileTokenRow(
    val customizationToken: Token<ITEM_CUSTOMIZATION>,
    val fileToken: Token<IMAGE>,
)
