package com.faire.shop_integration.link.internal

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandProductOptionInventoryService @Inject constructor(
    private val transactor: Transactor,
) {
    fun getAvailableQuantityByProductOptionToken(
        brandLinkId: Id<DbBrandLink>,
        posLinkId: Id<DbPosLink>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<String, Long> {
        return transactor.callPrimaryReadOnly { session ->
            val faireOptionTokenAndPosOptionIdPairs = BrandProductOptionMatchQueries
                .findMatchedByFaireOptionTokens(
                    session = session,
                    brandLinkId = brandLinkId,
                    faireOptionTokens = productOptionTokens.toList(),
                )
                .mapNotNull { dbMatch ->
                    dbMatch.posProductOptionId?.let { dbMatch.faireProductOptionToken to it }
                }

            if (faireOptionTokenAndPosOptionIdPairs.isEmpty()) {
                return@callPrimaryReadOnly mapOf()
            }

            val externalIdByPosOptionId = PosProductOptionQueries.findExternalIdAndNameByIds(
                session = session,
                posLinkId = posLinkId,
                ids = faireOptionTokenAndPosOptionIdPairs.mapToSet { it.second },
            ).mapValues { it.value.externalId }

            val faireOptionTokenAndExternalIdPairs = faireOptionTokenAndPosOptionIdPairs
                .mapNotNull { (faireOptionToken, posOptionId) ->
                    externalIdByPosOptionId[posOptionId]?.let { faireOptionToken to it }
                }

            if (faireOptionTokenAndExternalIdPairs.isEmpty()) {
                return@callPrimaryReadOnly mapOf()
            }

            val quantityByExternalId = InventoryCountQueries
                .getVariantLocationQuantities(
                    session = session,
                    posLinkId = posLinkId,
                    posProductOptionExternalIds = faireOptionTokenAndExternalIdPairs.mapToSet { it.second },
                )
                .mapKeys { it.key.id }
                .mapValues { (_, quantityByLocation) -> quantityByLocation.values.sum() }

            // A POS option may be matched to multiple Faire options; each gets the POS option's full
            // quantity. Sum across rows so that hypothetical multiple match rows for the same Faire option
            // are also handled cleanly.
            buildMap<String, Long> {
                for ((faireOptionToken, externalId) in faireOptionTokenAndExternalIdPairs) {
                    val quantity = quantityByExternalId[externalId] ?: 0L
                    merge(faireOptionToken.id, quantity, Long::plus)
                }
            }
        }
    }
}
