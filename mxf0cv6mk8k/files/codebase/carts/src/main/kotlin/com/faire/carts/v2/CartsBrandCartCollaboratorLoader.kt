package com.faire.carts.v2

import com.faire.carts.BrandCartCollaborator
import com.faire.carts.client.BrandCartCollaboratorLoader
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandCartCollaborator
import com.faire.carts.persistence.DbBrandCartCollaboratorProjectedQueryScope
import com.faire.carts.persistence.DbBrandCartCollaboratorTable
import com.faire.carts.persistence.DbBrandCartCollaboratorTableDefType
import com.faire.carts.persistence.DbBrandCartTableDef
import com.faire.carts.persistence.DbUser
import com.faire.carts.persistence.DbUserTableDef
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.users.AccountUserStatus
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CartsBrandCartCollaboratorLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : BrandCartCollaboratorLoader {
    override fun loadCartCollaboratorsByBrandCartToken(
        cartToken: Token<CART>,
        brandCartTokens: Collection<Token<BRAND_CART>>,
    ): Map<Token<BRAND_CART>, List<BrandCartCollaborator>> {
        return transactor.callReplicaReadOnly { session ->
            brandCartTokens
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .asSequence()
                .flatMap { tokensChunk ->
                    session.createYawnProjectedCriteria(DbBrandCartCollaboratorTable) { collaborators ->
                        val (brandCarts, users) = joinAndFilterToActiveRetailerCollaborators(collaborators)
                        addEq(brandCarts.cartToken, cartToken)
                        addIn(collaborators.brandCartToken, tokensChunk)
                        orderAsc(collaborators.createdAt)
                        project(
                            InternalBrandCartCollaboratorProjection.create(
                                brandToken = nullable(brandCarts.brandToken),
                                brandCartToken = nullable(collaborators.brandCartToken),
                                dbUser = collaborators.user,
                                createdAt = collaborators.createdAt,
                            ),
                        )
                    }.distinct().list().asSequence()
                }
                .map { it.toBrandCartCollaborator(wireAdapter) }
                .groupBy { it.brandCartToken }
        }
    }

    override fun loadCartCollaborators(
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<BrandCartCollaborator> {
        return transactor.callPrimaryReadOnly { session ->
            brandTokens
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .asSequence()
                .flatMap { tokensChunk ->
                    session.createYawnProjectedCriteria(DbBrandCartCollaboratorTable) { collaborators ->
                        val (brandCarts, users) = joinAndFilterToActiveRetailerCollaborators(collaborators)
                        addIn(brandCarts.brandToken, tokensChunk)
                        addEq(brandCarts.cartToken, cartToken)
                        orderAsc(collaborators.createdAt)
                        project(
                            InternalBrandCartCollaboratorProjection.create(
                                brandToken = nullable(brandCarts.brandToken),
                                brandCartToken = nullable(brandCarts.token),
                                dbUser = collaborators.user,
                                createdAt = collaborators.createdAt,
                            ),
                        )
                    }.distinct().list().asSequence()
                }
                .map { it.toBrandCartCollaborator(wireAdapter) }
                .toList()
        }
    }

    override fun loadCartCollaboratorsEmailData(
        session: ReadSession,
        brandCartToken: Token<BRAND_CART>,
    ): List<BrandCartCollaboratorLoader.BrandCartCollaboratorEmailData> {
        return session.createYawnProjectedCriteria(DbBrandCartCollaboratorTable) { collaborators ->
            val (brandCarts, users) = joinAndFilterToActiveRetailerCollaborators(collaborators)
            addEq(brandCarts.token, brandCartToken)
            orderAsc(collaborators.createdAt)
            project(
                CollaboratorEmailInfoProjection.create(
                    collaboratorUserToken = users.token,
                    collaboratorFirstName = users.firstName,
                    createdAt = collaborators.createdAt,
                ),
            )
        }.list().map { info ->
            BrandCartCollaboratorLoader.BrandCartCollaboratorEmailData().apply {
                collaboratorUserToken = info.collaboratorUserToken
                collaboratorFirstName = info.collaboratorFirstName
                createdAt = info.createdAt
            }
        }
    }

    private fun DbBrandCartCollaboratorProjectedQueryScope<*>.joinAndFilterToActiveRetailerCollaborators(
        collaborators: DbBrandCartCollaboratorTableDefType,
    ): Pair<DbBrandCartTableDef<DbBrandCartCollaborator>, DbUserTableDef<DbBrandCartCollaborator>> {
        val brandCarts = join(collaborators.brandCart)
        val users = join(collaborators.user)
        val accountUsers = join(users.accountUsers)
        addEq(accountUsers.retailerToken, brandCarts.retailerToken)
        addEq(accountUsers.status, AccountUserStatus.ACTIVE)
        return brandCarts to users
    }
}

@YawnProjection
internal data class CollaboratorEmailInfo(
    val collaboratorUserToken: Token<USER>,
    val collaboratorFirstName: String,
    val createdAt: DateTime,
)

// This class is used for projections, and then it is mapped to
// the BrandCartCollaboratorLoader.BrandCartCollaborator data class.
// This allows us to use carts service specific abstractions to
// gather more data (like profile picture).
@YawnProjection
internal data class InternalBrandCartCollaborator(
    val createdAt: DateTime,
    val dbUser: DbUser,
    val brandToken: Token<BRAND>?,
    val brandCartToken: Token<BRAND_CART>?,
) {
    fun toBrandCartCollaborator(wireAdapter: WireAdapter): BrandCartCollaborator {
        val collaborator = BrandCartCollaborator()
        collaborator.collaboratorUserToken = dbUser.token
        collaborator.collaboratorName = dbUser.fullName ?: ""
        collaborator.collaboratorFirstName = dbUser.firstName
        collaborator.profileImage = dbUser.getProfileImageOrDefault(wireAdapter)
        collaborator.placedOrderUserToken = null

        if (brandToken != null) {
            collaborator.brandToken = brandToken
        }

        if (brandCartToken != null) {
            collaborator.brandCartToken = brandCartToken
        }

        return collaborator
    }
}
