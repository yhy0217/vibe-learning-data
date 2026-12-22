package com.faire.carts.producers

import com.faire.carts.BrandCartCollaborator
import com.faire.carts.producers.qualifiers.BrandCartReviewRequests
import com.faire.carts.producers.qualifiers.ShouldReturnCollaboratorsInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.USER
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartCollaborator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AugmentedCartCollaboratorsProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        brandCartCollaborators: Map<Token<BRAND_CART>, List<BrandCartCollaborator>>,
        @BrandCartReviewRequests brandCartReviewRequests: Map<Token<BRAND_CART>, Token<USER>>,
        @ShouldReturnCollaboratorsInfo shouldReturnCollaboratorsInfo: Boolean,
    ): Map<Token<BRAND_CART>, List<CartCollaborator>> {
        if (!shouldReturnCollaboratorsInfo) return mapOf()

        return brandCartCollaborators.mapValues { (brandCartToken, collaborators) ->
            collaborators.map { enrichCartCollaborator(it, sessionData.userToken, brandCartReviewRequests[brandCartToken]) }
        }
    }

    private fun enrichCartCollaborator(
        collaborator: BrandCartCollaborator,
        currentUserToken: Token<USER>?,
        requesterUserToken: Token<USER>?,
    ): CartCollaborator {
        return CartCollaborator(
            fullName = formatCollaboratorName(collaborator.collaboratorName, collaborator.collaboratorUserToken, currentUserToken),
            firstName = formatCollaboratorName(collaborator.collaboratorFirstName, collaborator.collaboratorUserToken, currentUserToken),
            subText = when (collaborator.collaboratorUserToken) {
                requesterUserToken -> stringTranslator.get("cart_filters.filter_section.submitted_for_review")
                else -> null
            },
            profileImage = collaborator.profileImage,
            userToken = collaborator.collaboratorUserToken.id,
            brandCartToken = collaborator.brandCartToken.id,
        )
    }

    private fun formatCollaboratorName(name: String, collaboratorUserToken: Token<USER>, currentUserToken: Token<USER>?): String {
        return when (collaboratorUserToken) {
            currentUserToken -> stringTranslator.get("brand_cart_collaborator.currently_logged_in", name)
            else -> name
        }
    }
}
