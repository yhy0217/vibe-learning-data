package com.faire.catalogs.client.fake

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

/**
 * This is a special case of our fake client implementation. The required data isn't represented in events as it's a
 * direct RPC. Other fakes use events, this needs to be a mock specifically to cover this use case.
 */
@Singleton
class MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer @Inject internal constructor() :
    CatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer,
    ResettableFake {
    private val productVariationMapLocalizedData =
        ConcurrentHashMap<Pair<Token<PRODUCT>, Long>, InternalGetProductVariationLocalizedDataResponse>()

    override fun reset() {
        productVariationMapLocalizedData.clear()
    }

    fun provideVariationMapLocalizedDataResponse(
        productToken: Token<PRODUCT>,
        localizedData: InternalGetProductVariationLocalizedDataResponse,
        version: Long = 0,
    ) {
        productVariationMapLocalizedData[productToken to version] = localizedData
    }

    override fun GetProductVariationMapLocalizedData(
        request: InternalGetProductVariationLocalizedDataRequest,
    ): InternalGetProductVariationLocalizedDataResponse {
        // no request recording due to dependency issues
        // refactor test modules to inject FakeRpcClientRequestRecorder if required later

        val productToken = request.productToken!!.toValidatedToken<PRODUCT>()
        val version = requireNotNull(request.version)
        return productVariationMapLocalizedData.getOrElse(productToken to version) {
            // If no value is mocked, we return no entries found. This matches the API definition.
            InternalGetProductVariationLocalizedDataResponse(
                productToken = productToken.id,
                version = version,
                entries = listOf(),
            )
        }
    }
}
