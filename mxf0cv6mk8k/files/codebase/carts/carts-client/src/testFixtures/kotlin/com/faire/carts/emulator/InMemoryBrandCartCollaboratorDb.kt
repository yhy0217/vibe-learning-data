package com.faire.carts.emulator

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.USER
import com.faire.common.getAllIfPresent
import com.faire.proto.data.CartCollaborator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InMemoryBrandCartCollaboratorDb @Inject constructor(
    private val cartUserDb: InMemoryCartUserDb,
) {
    private val collaboratorTokensByBrandCartToken = mutableMapOf<Token<BRAND_CART>, MutableList<Token<USER>>>()

    fun addCollaborator(
        brandCartToken: Token<BRAND_CART>,
        userToken: Token<USER>,
    ) {
        collaboratorTokensByBrandCartToken.putIfAbsent(brandCartToken, mutableListOf())
        collaboratorTokensByBrandCartToken.getValue(brandCartToken).add(userToken)
    }

    fun getCollaborators(
        brandCartTokens: Set<Token<BRAND_CART>>,
    ): Map<Token<BRAND_CART>, List<CartCollaborator>> {
        return collaboratorTokensByBrandCartToken.getAllIfPresent(brandCartTokens)
            .mapValues { (brandCartToken, collaboratorTokens) ->
                collaboratorTokens.mapNotNull { collaboratorToken ->
                    val userData = cartUserDb.loadUser(collaboratorToken)

                    if (!userData.active) {
                        return@mapNotNull null
                    }

                    CartCollaborator(
                        fullName = userData.fullName,
                        firstName = userData.firstName,
                        profileImage = userData.profileImage,
                        userToken = userData.token.id,
                        brandCartToken = brandCartToken.id,
                    )
                }
            }
    }
}
