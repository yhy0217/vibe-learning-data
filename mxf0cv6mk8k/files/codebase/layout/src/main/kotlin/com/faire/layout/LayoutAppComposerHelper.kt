package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.BrandRelationshipQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import jakarta.inject.Inject
import kotlin.text.isBlank

internal class LayoutAppComposerHelper @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val faireDirectBrandAliasProvider: FaireDirectBrandAliasProvider,
    private val sessionDataProvider: SessionDataProvider,
) : LayoutComposerHelper {
    override fun hasRelationship(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandRelationshipQueries.hasNonExpiredOrConfirmedByRetailer(
                session,
                retailerToken = retailerToken,
                now = clock.currentDateTime(),
                brandToken = brandToken,
            )
        }
    }

    override fun isFaireDirectLinkOrBrandPreviewing(): Boolean {
        return isFaireDirectLink() || isBrandPreviewing()
    }

    override fun isBrandPreviewing(): Boolean {
        val userRoles = sessionDataProvider.get()?.userRoles ?: return false
        val previewingRoles = setOf(UserRole.MAKER, UserRole.MAKER_EDITOR)
        return userRoles.any { it in previewingRoles }
    }

    private fun isFaireDirectLink(): Boolean {
        val brandSubdomain = faireDirectBrandAliasProvider.get()?.takeUnless { it.isBlank() } ?: return false
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.singleOrNullByTokenOrAlias(session, brandSubdomain) != null
        }
    }
}
