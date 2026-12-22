// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.email.EmailAddress
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.AccountDataProvider
import com.faire.core.session.ExternalApiBrandSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.buildFromSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.proto.data.Product
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.faire.users.UserQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val BPO_USER_ROLES = setOf(UserRole.ADMIN, UserRole.MAKER_EDITOR, UserRole.RETAILER_EDITOR)

@Singleton
internal class BackendProductCreationSourceTracker @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val accountDataProviderFactory: AccountDataProvider.Factory,
    private val externalApiBrandSessionProvider: ActionScopedOptional<ExternalApiBrandSessionData>,
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
) : ProductCreationSourceTracker {
    override fun getSourceForCurrentUserWith(createdWith: Product.CreatedWith): ProductCreationSource {
        val sessionData = sessionDataProvider.get()
        val accountData = sessionData?.let { accountDataProviderFactory.buildFromSession(it) }
        val user = accountData?.impersonator ?: accountData?.user
        val userToken = sessionData?.impersonatorToken ?: sessionData?.userToken
        return ProductCreationSource(
            createdBy = user?.getCreationSourceClassification(),
            createdByUserToken = userToken,
            createdWith = createdWith,
        )
    }

    @Deprecated("Use the other overload instead")
    override fun getSourceForUserWith(createdWith: Product.CreatedWith, userId: Long?): ProductCreationSource {
        val user = userId?.let { id ->
            transactor.callReplicaReadOnly { session ->
                val dbUser = UserQueries.findById(session, id.toId())
                wireAdapter.toWire(dbUser)
            }
        }
        return ProductCreationSource(
            createdBy = user?.getCreationSourceClassification(),
            createdByUserToken = user?.token?.toToken(),
            createdWith = createdWith,
        )
    }

    override fun getSourceForUserWith(createdWith: Product.CreatedWith, userToken: Token<USER>?): ProductCreationSource {
        val user = userToken?.let { token ->
            transactor.callReplicaReadOnly { session ->
                val dbUser = UserQueries.findByToken(session, token)
                wireAdapter.toWire(dbUser)
            }
        }
        return ProductCreationSource(
            createdBy = user?.getCreationSourceClassification(),
            createdByUserToken = userToken,
            createdWith = createdWith,
        )
    }

    override fun getSourceForCurrentApiPartner(createdWith: Product.CreatedWith): ProductCreationSource {
        val session = externalApiBrandSessionProvider.getOrThrow()
        val changeSource = ExternalApiChangeActorResolver.changeSource(session.authentication, createdWith)
        val actingUserToken = ExternalApiChangeActorResolver.actingUserToken(session.authentication)
            ?: return ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = null,
                createdWith = changeSource,
                createdWithApiPartnerToken = session.apiPartnerToken,
            )
        val actingUserSource = getSourceForUserWith(changeSource, actingUserToken)
        return actingUserSource.copy(
            createdBy = actingUserSource.createdBy ?: Product.CreatedBy.BRAND,
            createdWithApiPartnerToken = session.apiPartnerToken,
        )
    }
}

private fun User.getCreationSourceClassification(): Product.CreatedBy? {
    return when {
        UserRole.MAKER in roles -> Product.CreatedBy.BRAND
        EmailAddress.parse(emailAddress)?.domainPart() == "faire.com" -> Product.CreatedBy.FAIRE
        BPO_USER_ROLES.intersect(roles.toSet()).isNotEmpty() -> Product.CreatedBy.BPO
        UserRole.RETAILER in roles || UserRole.GUEST_RETAILER in roles -> Product.CreatedBy.RETAILER
        else -> null
    }
}
