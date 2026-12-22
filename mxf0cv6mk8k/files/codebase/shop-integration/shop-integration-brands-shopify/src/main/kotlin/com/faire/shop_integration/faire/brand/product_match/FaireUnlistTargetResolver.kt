package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.proto.data.Product
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal object FaireUnlistTargetResolver {
    fun resolveUnlistTargets(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        deletedPosOptionIds: Set<Id<DbPosProductOption>>,
        matchesForDeletedPosOptions: Collection<DbBrandProductOptionMatch>,
    ): FaireUnlistTargets {
        if (deletedPosOptionIds.isEmpty() || matchesForDeletedPosOptions.isEmpty()) {
            return FaireUnlistTargets.EMPTY
        }

        val affectedOptionsByProduct = matchesForDeletedPosOptions
            .map { it.faire_product_option }
            .distinctBy { it.token }
            .groupBy { it.product }

        val productTokens = mutableSetOf<Token<PRODUCT>>()
        val optionTargets = mutableListOf<FaireProductOptionsToUnlist>()
        val candidateProductTokens = affectedOptionsByProduct.mapNotNullTo(mutableSetOf()) { (dbProduct, _) ->
            val liveOptions = dbProduct.undeletedOptions
            dbProduct.token.takeIf {
                liveOptions.isNotEmpty() &&
                    liveOptions.all { it.isUnlistedOnPos(brandLinkId, deletedPosOptionIds) }
            }
        }
        val faireProductTokensWithLivePosProduct =
            BrandProductOptionMatchQueries.findFaireProductTokensWithLivePosProduct(
                session = session,
                brandLinkId = brandLinkId,
                faireProductTokens = candidateProductTokens,
                deletedPosOptionIds = deletedPosOptionIds,
            )
        for ((dbProduct, affectedOptions) in affectedOptionsByProduct) {
            if (dbProduct.token in candidateProductTokens) {
                if (dbProduct.token !in faireProductTokensWithLivePosProduct) {
                    productTokens += dbProduct.token
                }
                continue
            }

            val optionTokens = affectedOptions
                .filter {
                    it.lifecycle_state2 == Product.LifecycleState.PUBLISHED &&
                        it.isUnlistedOnPos(brandLinkId, deletedPosOptionIds)
                }
                .mapToSet { it.token }
            if (optionTokens.isNotEmpty()) {
                optionTargets += FaireProductOptionsToUnlist(
                    brandToken = dbProduct.brand_token,
                    productToken = dbProduct.token,
                    optionTokens = optionTokens,
                )
            }
        }

        return FaireUnlistTargets(productTokens = productTokens, optionTargets = optionTargets)
    }

    private fun DbFaireBrandProductOption.isUnlistedOnPos(
        brandLinkId: Id<DbBrandLink>,
        deletedPosOptionIds: Set<Id<DbPosProductOption>>,
    ): Boolean {
        val matchesInBrandLink = matches.filter { it.brand_link.id == brandLinkId }
        if (matchesInBrandLink.isEmpty()) return false

        return matchesInBrandLink.none { match ->
            val dbPosProductOption = match.pos_product_option ?: return@none false
            !dbPosProductOption.deleted && dbPosProductOption.id !in deletedPosOptionIds
        }
    }
}

internal data class FaireUnlistTargets(
    val productTokens: Set<Token<PRODUCT>>,
    val optionTargets: List<FaireProductOptionsToUnlist>,
) {
    companion object {
        val EMPTY = FaireUnlistTargets(productTokens = setOf(), optionTargets = listOf())
    }
}

internal data class FaireProductOptionsToUnlist(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val optionTokens: Set<Token<PRODUCT_OPTION>>,
)
