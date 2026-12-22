package com.faire.layout.proximity_insight

import com.faire.address.LatLong
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.persistence.RetailerStoreQueries
import com.faire.persistence.Transactor
import com.faire.proximity_insight.RetailerLocationRows
import com.faire.proximity_insight.RetailerStoreRow
import com.faire.proximity_insight.StorefrontH3CellResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Layout's [StorefrontH3CellResolver.DataLoader], over its replicated retailer, store and address views. */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutStorefrontLocationDataLoader @Inject constructor(
    private val transactor: Transactor,
) : StorefrontH3CellResolver.DataLoader {
    override fun loadRetailerLocations(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, RetailerLocationRows> {
        if (retailerTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            val storeRows = RetailerStoreQueries.findStoreLocationRowsByRetailerTokens(session, retailerTokens)
            val latLongsByAddressToken = AddressQueries.findLatLongsByTokens(
                session,
                storeRows.mapNotNullToSet { it.storefrontAddressToken },
            )
            val bestAddressH3Indexes = RetailerQueries.getBestAddressH3IndexesByTokens(session, retailerTokens)

            val storeRowsByRetailerToken = storeRows.groupBy { it.retailerToken }
            storeRowsByRetailerToken.keys.union(bestAddressH3Indexes.keys).associateWith { retailerToken ->
                RetailerLocationRows(
                    storeRows = storeRowsByRetailerToken[retailerToken].orEmpty()
                        .map { it.toRetailerStoreRow(latLongsByAddressToken) },
                    bestAddressH3Index = bestAddressH3Indexes[retailerToken],
                )
            }
        }
    }

    private fun RetailerStoreQueries.RetailerStoreLocationRow.toRetailerStoreRow(
        latLongsByAddressToken: Map<Token<ADDRESS>, LatLong>,
    ): RetailerStoreRow {
        return RetailerStoreRow(
            deleted = deleted,
            storefrontLatLong = toStorefrontLatLong(latLongsByAddressToken),
        )
    }

    private fun RetailerStoreQueries.RetailerStoreLocationRow.toStorefrontLatLong(
        latLongsByAddressToken: Map<Token<ADDRESS>, LatLong>,
    ): LatLong? {
        return storefrontAddressToken?.let { latLongsByAddressToken[it] }
    }
}
