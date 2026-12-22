package com.faire.carts.client

import com.faire.carts.BrandCartCollaborator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.CartCollaborator
import com.faire.proto.data.CollaborationInfo
import org.joda.time.DateTime

@TagProductArea(ProductArea.CART_COLLABORATION)
interface BrandCartCollaboratorLoader {
    fun loadCartCollaboratorsByBrandCartToken(
        cartToken: Token<CART>,
        brandCartTokens: Collection<Token<BRAND_CART>>,
    ): Map<Token<BRAND_CART>, List<BrandCartCollaborator>>

    fun loadCartCollaborators(
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<BrandCartCollaborator>

    fun loadCartCollaboratorsEmailData(
        session: ReadSession,
        brandCartToken: Token<BRAND_CART>,
    ): List<BrandCartCollaboratorEmailData>

    companion object {

        // Util function to create the client data model CollaborationInfo from a list of BrandCartCollaborator
        // TODO(noah): consider renaming this loadCollaborationInfo and doing the load and transformation
        // in the same fell swoop
        fun createCollaborationInfo(sortedBrandCartCollaborators: List<BrandCartCollaborator>?): CollaborationInfo? {
            if (sortedBrandCartCollaborators.isNullOrEmpty()) {
                return null
            }

            // the first collaborator is assumed to be the primary collaborator
            val primaryCollaborator = sortedBrandCartCollaborators.first()
            val secondaryCollaborator = if (sortedBrandCartCollaborators.size > 1) {
                CartCollaborator(
                    fullName = sortedBrandCartCollaborators[1].collaboratorName,
                    firstName = sortedBrandCartCollaborators[1].collaboratorFirstName,
                    userToken = sortedBrandCartCollaborators[1].collaboratorUserToken.id,
                )
            } else {
                null
            }

            return CollaborationInfo(
                primaryCartCollaborator = CartCollaborator(
                    fullName = primaryCollaborator.collaboratorName,
                    firstName = primaryCollaborator.collaboratorFirstName,
                    userToken = primaryCollaborator.collaboratorUserToken.id,
                ),
                secondaryCartCollaborator = secondaryCollaborator,
                totalCollaboratorCount = sortedBrandCartCollaborators.size,
            )
        }
    }

    class BrandCartCollaboratorEmailData {
        lateinit var collaboratorUserToken: Token<USER>
        lateinit var collaboratorFirstName: String
        lateinit var createdAt: DateTime
    }
}
