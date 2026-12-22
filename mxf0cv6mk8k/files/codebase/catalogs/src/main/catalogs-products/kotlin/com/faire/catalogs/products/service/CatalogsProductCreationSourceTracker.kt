package com.faire.catalogs.products.service

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSourceTracker
import com.faire.proto.data.Product
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsProductCreationSourceTracker @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
) : ProductCreationSourceTracker {
    override fun getSourceForCurrentUserWith(createdWith: Product.CreatedWith): ProductCreationSource {
        val sessionData = sessionDataProvider.getOrThrow()
        val userToken = requireNotNull(
            if (sessionData.isEmployeeImpersonating) {
                sessionData.impersonatorToken
            } else {
                sessionData.userToken
            },
        )

        return ProductCreationSource(
            createdBy = sessionData.getCreationSourceClassification(),
            createdByUserToken = userToken,
            createdWith = createdWith,
        )
    }

    // this is used by bulk csv imports which determine the creation source based on the user
    // who submitted the import. this is not currently migrating to catalogs and if/when it does we should apply
    // a similar approach to the external api, where the request in monolith resolves the creation source
    // and provides it to catalogs
    @Deprecated("Use the other overload instead")
    override fun getSourceForUserWith(createdWith: Product.CreatedWith, userId: Long?): ProductCreationSource {
        error("Unsupported in catalogs")
    }

    override fun getSourceForUserWith(
        createdWith: Product.CreatedWith,
        userToken: Token<USER>?,
    ): ProductCreationSource {
        error("Unsupported in catalogs")
    }

    // external api is staying in backend, so calls from the external api must provide a creation source
    override fun getSourceForCurrentApiPartner(createdWith: Product.CreatedWith): ProductCreationSource {
        error("Unsupported in catalogs")
    }
}

private val BPO_USER_ROLES = setOf(UserRole.ADMIN, UserRole.MAKER_EDITOR, UserRole.RETAILER_EDITOR)

private fun SessionData.getCreationSourceClassification(): Product.CreatedBy? {
    return when {
        userRoles.contains(UserRole.MAKER) -> Product.CreatedBy.BRAND
        isFaireWorker -> Product.CreatedBy.FAIRE
        BPO_USER_ROLES.intersect(userRoles.toSet()).isNotEmpty() -> Product.CreatedBy.BPO
        UserRole.RETAILER in userRoles || UserRole.GUEST_RETAILER in userRoles -> Product.CreatedBy.RETAILER
        else -> null
    }
}
