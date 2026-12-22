package com.faire.layout

import com.faire.common.TokenCharGenerators
import com.faire.common.grpc.TestGrpcCall
import com.faire.common.test.ResettableFake
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FetchBrandTilesRequest
import com.faire.proto.data.FetchBrandTilesResponse
import com.faire.proto.data.FetchLeanProductTilesRequest
import com.faire.proto.data.FetchLeanProductTilesResponse
import com.faire.proto.data.InternalLayoutServiceClient
import com.faire.proto.data.LeanProductTile
import com.faire.proto.logging.ProductContainerDefinition
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeInternalLayoutServiceClient @Inject internal constructor() : InternalLayoutServiceClient, ResettableFake {
    var lastGeneratedProductRequestId: String? = null
    var lastGeneratedBrandRequestId: String? = null

    var getInternalFetchLeanProductTilesProductTokens: List<String>? = null
        protected set

    var getInternalFetchBrandTilesProductTokens: List<String>? = null
        protected set

    var lastProductContainerDefinition: ProductContainerDefinition? = null
        protected set

    var onFetchLeanProductTiles: ((FetchLeanProductTilesRequest) -> Unit)? = null

    override fun InternalFetchLeanProductTiles(): GrpcCall<FetchLeanProductTilesRequest, FetchLeanProductTilesResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            onFetchLeanProductTiles?.invoke(request)
            getInternalFetchLeanProductTilesProductTokens = request.productTokens
            lastProductContainerDefinition = request.productContainerDefinition
            lastGeneratedProductRequestId = request.requestId ?: generateRequestId()
            FetchLeanProductTilesResponse(
                requestId = lastGeneratedProductRequestId,
                products = request.productTokens.map { token ->
                    LeanProductTile(
                        product = LeanProductTile.LeanProduct(
                            token = token,
                            brandToken = "b_$token",
                            impressionId = "impression_for_$token",
                        ),
                    )
                },
                brands = request.productTokens.map { token ->
                    "b_$token"
                }.associateWith { token ->
                    LeanProductTile.Brand(
                        token = token,
                    )
                },
            )
        }
    }

    override fun InternalFetchBrandTiles():
        GrpcCall<FetchBrandTilesRequest, FetchBrandTilesResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            getInternalFetchBrandTilesProductTokens = request.brandTokens
            lastGeneratedBrandRequestId = request.requestId ?: generateRequestId()
            FetchBrandTilesResponse(
                requestId = lastGeneratedBrandRequestId,
                brands = request.brandTokens.map { token ->
                    BrandTile(
                        token = token,
                        impressionId = "impression_for_$token",
                    )
                },
            )
        }
    }

    override fun reset() {
        lastGeneratedProductRequestId = null
        lastGeneratedBrandRequestId = null
        getInternalFetchLeanProductTilesProductTokens = null
        getInternalFetchBrandTilesProductTokens = null
        lastProductContainerDefinition = null
        onFetchLeanProductTiles = null
    }

    private fun generateRequestId(): String = TokenCharGenerators.FAST_RANDOM.generate(25)
}
