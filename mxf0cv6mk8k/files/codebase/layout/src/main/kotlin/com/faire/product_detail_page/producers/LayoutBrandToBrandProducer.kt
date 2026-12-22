package com.faire.product_detail_page.producers

import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.LayoutBrandToBrandConverter.toBrandProto
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Supplies the monolith [Brand] to the ported PDP producers, which are typed on [Brand] rather than on Layout's
 * own [LayoutBrand].
 *
 * Producers V3 derives graph edges from parameter types, so a graph that only produces [LayoutBrand] cannot
 * satisfy a producer declaring `brand: Brand`. Converting once here — instead of inline in each ported producer
 * — keeps those ports literal code moves and confines the field gaps to
 * `com.faire.product_detail_page.LayoutBrandToBrandConverter`, whose KDoc records them.
 */
@Singleton
internal class LayoutBrandToBrandProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(layoutBrand: LayoutBrand): Brand {
        val shipsFromAddressToken = layoutBrand.shipsFromAddressToken?.toToken<ADDRESS>()
        val ownerUserToken = layoutBrand.ownerUserToken?.toToken<USER>()
        val related = if (shipsFromAddressToken == null && ownerUserToken == null) {
            RelatedReplicaRows(shipsFromAddress = null, ownerFirstName = null)
        } else {
            transactor.callReplicaReadOnly { session ->
                RelatedReplicaRows(
                    shipsFromAddress = shipsFromAddressToken?.let {
                        AddressQueries.findAddressProtoOrNull(session, it)
                    },
                    ownerFirstName = ownerUserToken?.let { LayoutUserQueries.findFirstNameByUserToken(session, it) },
                )
            }
        }
        return layoutBrand.toBrandProto(
            shipsFromAddress = related.shipsFromAddress,
            ownerFirstName = related.ownerFirstName,
        )
    }

    private data class RelatedReplicaRows(
        val shipsFromAddress: Address?,
        val ownerFirstName: String?,
    )
}
