package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.protos.toProductPromotedTypes
import com.faire.core.protos.toPromotedTypes
import com.faire.proto.data.MediaAssetOverride
import com.faire.proto.data.Product
import com.faire.proto.data.PromotedTypeList
import com.faire.search.ProductsCatNavClient
import com.faire.proto.data.RpcProduct as RpcProductProto

data class ProductForEnrichment(
    val token: Token<PRODUCT>,
    val promotedBy: List<Product.PromotedType> = listOf(),
    val isPromoted: Boolean? = null,
    val impressionId: String? = null,
    /** Set by search when this candidate should render with a non-default media format or asset. */
    val mediaAssetOverride: MediaAssetOverride? = null,
    val originatingDataFetchV2Id: String? = null,
    val postSlottingCandidateSetId: String? = null,
    val cachedRequestId: String? = null,
) {
    /**
     * Inverse of [fromProto]; [impressionId] maps back to [RpcProductProto.productCandidateId] so
     * search-issued impression ids survive the round trip.
     */
    fun toProto(): RpcProductProto {
        return RpcProductProto(
            token = token.id,
            promotedTypeList = PromotedTypeList(promotedTypes = promotedBy.toPromotedTypes()),
            productCandidateId = impressionId,
            isPromoted = isPromoted,
            mediaAssetOverride = mediaAssetOverride,
            originatingDataFetchV2Id = originatingDataFetchV2Id,
        )
    }

    companion object {
        fun fromCatNav(response: ProductsCatNavClient.ProductsCatNavResponse): List<ProductForEnrichment> {
            return List(response.productTokens.size) { idx ->
                ProductForEnrichment(
                    token = response.productTokens[idx],
                    promotedBy = response.promotedTypesByIndex[idx]?.promotedTypes?.toProductPromotedTypes() ?: listOf(),
                    isPromoted = response.promotedTypesByIndex[idx]?.promotedTypes?.isNotEmpty(),
                    impressionId = response.impressionIdByIndex[idx],
                )
            }
        }

        fun fromProto(proto: RpcProductProto, postSlottingCandidateSetId: String? = null): ProductForEnrichment {
            return ProductForEnrichment(
                token = proto.token!!.toToken(),
                promotedBy = proto.promotedTypeList?.promotedTypes?.toProductPromotedTypes() ?: listOf(),
                isPromoted = proto.isPromoted,
                impressionId = proto.productCandidateId,
                mediaAssetOverride = proto.mediaAssetOverride,
                originatingDataFetchV2Id = proto.originatingDataFetchV2Id,
                postSlottingCandidateSetId = postSlottingCandidateSetId,
            )
        }
    }
}
