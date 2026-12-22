package com.faire.carts.validators

import com.faire.carts.persistence.AccountUserQueries
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.images.InternalImageClient
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ItemCustomization
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ImageCustomizationOwnershipResolver @Inject constructor(
    private val internalImageClient: InternalImageClient,
    private val transactor: Transactor,
) {
    fun prefetchUnsavedImageOwners(
        cartToken: Token<CART>,
        customizations: Iterable<ItemCustomization>,
    ): Map<Token<IMAGE>, Token<USER>> {
        val customizationsWithFiles = customizations.filter { it.fileToken?.toTokenOrNull<IMAGE>() != null }
        if (customizationsWithFiles.isEmpty()) return mapOf()

        val savedFileTokenByCustomizationToken = transactor.callPrimaryReadOnly { session ->
            ItemCustomizationQueries.findSavedFileTokens(
                session = session,
                cartToken = cartToken,
                customizationTokens = customizationsWithFiles.mapNotNull { it.token?.toTokenOrNull<ITEM_CUSTOMIZATION>() },
            )
        }
        return fetchImageOwners(unsavedFileTokens(customizationsWithFiles, savedFileTokenByCustomizationToken))
    }

    fun fetchImageOwners(fileTokens: Set<Token<IMAGE>>): Map<Token<IMAGE>, Token<USER>> {
        if (fileTokens.isEmpty()) return mapOf()

        return internalImageClient.getInternalImages(fileTokens)
            .mapNotNull { image ->
                val ownerUserToken = image.ownerUserToken ?: return@mapNotNull null
                image.token!!.toToken<IMAGE>() to ownerUserToken.toToken<USER>()
            }
            .toMap()
    }

    fun resolveOwnership(
        session: ReadSession,
        cartToken: Token<CART>,
        requestCustomizations: List<ItemCustomization>,
        retailerToken: Token<RETAILER>?,
        brandTokens: Set<Token<BRAND>>,
        ownerUserTokenByImageToken: Map<Token<IMAGE>, Token<USER>>,
    ): ImageCustomizationOwnership {
        val customizationsWithFiles = requestCustomizations.filter { it.fileToken?.toTokenOrNull<IMAGE>() != null }
        if (customizationsWithFiles.isEmpty()) {
            return ImageCustomizationOwnership(mapOf(), setOf(), mapOf(), retailerToken, mapOf())
        }

        val savedFileTokenByCustomizationToken = ItemCustomizationQueries.findSavedFileTokens(
            session = session,
            cartToken = cartToken,
            customizationTokens = customizationsWithFiles.mapNotNull { it.token?.toTokenOrNull<ITEM_CUSTOMIZATION>() },
        )
        val unsavedFileTokens = unsavedFileTokens(customizationsWithFiles, savedFileTokenByCustomizationToken)
        val ownerUserTokenByUnsavedImageToken = ownerUserTokenByImageToken.filterKeys { it in unsavedFileTokens }
        val ownerUserTokens = ownerUserTokenByUnsavedImageToken.values.toSet()
        val retailerUserTokens = retailerToken
            ?.let {
                AccountUserQueries.getUserTokensBelongingToRetailer(
                    session = session,
                    userTokens = ownerUserTokens,
                    retailerToken = it,
                )
            }
            .orEmpty()
        val brandTokensByUserToken = AccountUserQueries
            .getBrandUsers(session = session, userTokens = ownerUserTokens, brandTokens = brandTokens)
            .groupBy({ it.userToken }, { it.brandToken })

        return ImageCustomizationOwnership(
            savedFileTokenByCustomizationToken = savedFileTokenByCustomizationToken,
            retailerOwnedImageTokens = ownerUserTokenByUnsavedImageToken.filterValues { it in retailerUserTokens }.keys,
            brandTokensByImageToken = ownerUserTokenByUnsavedImageToken
                .mapValues { (_, ownerUserToken) -> brandTokensByUserToken[ownerUserToken].orEmpty().toSet() }
                .filterValues { it.isNotEmpty() },
            retailerToken = retailerToken,
            ownerUserTokenByUnsavedImageToken = ownerUserTokenByUnsavedImageToken,
        )
    }

    private fun unsavedFileTokens(
        customizations: List<ItemCustomization>,
        savedFileTokenByCustomizationToken: Map<Token<ITEM_CUSTOMIZATION>, Token<IMAGE>>,
    ): Set<Token<IMAGE>> = customizations
        .filterNot { isSaved(it, savedFileTokenByCustomizationToken) }
        .mapNotNullToSet { it.fileToken?.toTokenOrNull<IMAGE>() }
}

internal data class ImageCustomizationOwnership(
    val savedFileTokenByCustomizationToken: Map<Token<ITEM_CUSTOMIZATION>, Token<IMAGE>>,
    val retailerOwnedImageTokens: Set<Token<IMAGE>>,
    val brandTokensByImageToken: Map<Token<IMAGE>, Set<Token<BRAND>>>,
    val retailerToken: Token<RETAILER>?,
    private val ownerUserTokenByUnsavedImageToken: Map<Token<IMAGE>, Token<USER>>,
) {
    fun ownerUserToken(fileToken: String): Token<USER>? =
        fileToken.toTokenOrNull<IMAGE>()?.let { ownerUserTokenByUnsavedImageToken[it] }

    fun isOwned(customization: ItemCustomization, brandToken: Token<BRAND>?): Boolean {
        val fileToken = customization.fileToken?.toTokenOrNull<IMAGE>() ?: return false
        return isSaved(customization, savedFileTokenByCustomizationToken) ||
            fileToken in retailerOwnedImageTokens ||
            (brandToken != null && brandToken in brandTokensByImageToken[fileToken].orEmpty())
    }
}

private fun isSaved(
    customization: ItemCustomization,
    savedFileTokenByCustomizationToken: Map<Token<ITEM_CUSTOMIZATION>, Token<IMAGE>>,
): Boolean {
    val customizationToken = customization.token?.toTokenOrNull<ITEM_CUSTOMIZATION>() ?: return false
    return savedFileTokenByCustomizationToken[customizationToken] == customization.fileToken?.toTokenOrNull<IMAGE>()
}
