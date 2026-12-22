package com.faire.catalogs.client.fake

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.products.getProductOptions
import com.faire.catalogs.products.singleVariationMap
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer {
    override fun GetProductOptionsLocalizedData(
        request: InternalGetProductOptionsLocalizedDataRequest,
    ): InternalGetProductOptionsLocalizedDataResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::GetProductOptionsLocalizedData, request)
        val productOptionsMap = serviceEventFixture
            .getProductOptions(request.productOptionTokens.mapToSet { it.toValidatedToken() })

        val variationMap = productOptionsMap.values.firstOrNull()
            ?.let { serviceEventFixture.singleVariationMap(it.productToken) }

        return InternalGetProductOptionsLocalizedDataResponse(
            productOptionLocalizedData = productOptionsMap
                .mapKeys { (token, _) -> token.id }
                .mapValues { (_, ev) ->
                    ProductOptionLocalizedData(
                        variationFields = ev.variationFieldsByLocale.entries.map { (locale, fields) ->
                            ProductOptionLocalizedData.LocaleKeyVariationFieldsPair(
                                localeKey = locale.toProto(),
                                variationFields = ProductOptionLocalizedData.VariationFields(
                                    styleName = fields.styleName,
                                    styleGroupName = fields.styleGroupName,
                                ),
                            )
                        },
                    )
                },
            version = variationMap?.version,
        )
    }
}
