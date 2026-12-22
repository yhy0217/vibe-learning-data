package com.faire.catalogs.client.fake

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.softDeleteProductLeadTimeIfPresent
import com.faire.catalogs.products.updateProductLeadTime
import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceClient
import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceUpdateProductLeadTimeBlockingServer
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeRequest
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogLeadTimeRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsMigratingLeadTimeApiRPCServiceUpdateProductLeadTimeBlockingServer {
    override fun UpdateProductLeadTime(request: UpdateProductLeadTimeRequest): UpdateProductLeadTimeResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsMigratingLeadTimeApiRPCServiceClient::UpdateProductLeadTime,
            request,
        )

        val productToken = requireRequestNotNull(request.productToken) { "productToken" }.toToken<PRODUCT>()
        val product = serviceEventFixture.singleProductOrNull(productToken)
        requireRequest(product != null && product.lifecycleState != Product.LifecycleState.SOFT_DELETED) {
            "Product not found: ${productToken.id}"
        }
        val leadTimeConfig = request.leadTimeConfig
        if (leadTimeConfig == null ||
            (leadTimeConfig.lowerBoundLeadTimeDays == null && leadTimeConfig.upperBoundLeadTimeDays == null)
        ) {
            serviceEventFixture.softDeleteProductLeadTimeIfPresent(productToken)
            return UpdateProductLeadTimeResponse()
        }

        val lowerBound = leadTimeConfig.lowerBoundLeadTimeDays
        val upperBound = leadTimeConfig.upperBoundLeadTimeDays
        if ((lowerBound != null && lowerBound < 0) || (upperBound != null && upperBound < 0)) {
            throw badRequest("leadTimeConfig bounds must be non-negative")
        }
        if (lowerBound != null && upperBound != null && lowerBound > upperBound) {
            throw ProductValidationException(
                type = LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND,
                fieldName = "leadTimeConfig",
            )
        }

        serviceEventFixture.updateProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = lowerBound,
            upperBoundLeadTimeDays = upperBound,
        )

        return UpdateProductLeadTimeResponse()
    }
}
