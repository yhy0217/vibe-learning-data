package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.endpoint.UpdateTariffInformationApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisUpdateTariffInformationBlockingServer
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.RecordedMetadata
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.UpdateProductTariffInformationRequest
import com.faire.proto.data.UpdateProductTariffInformationResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.TARIFF_CODES)
@OpenForTesting
internal class UpdateTariffInformationAction @Inject constructor(
    private val updateTariffInformationApiHelper: UpdateTariffInformationApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisUpdateTariffInformationBlockingServer {

    @Post("/api/catalogs/v2/product/update-tariff-information")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @LogResponse
    @LogRequest
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @EndpointPriority(priority = Priority.CRITICAL)
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @RecordProductsInfraHealthMetadata(
        request = UpdateProductTariffInformationRequestMetadataComputer::class,
        response = UpdateProductTariffInformationResponseMetadataComputer::class,
    )
    fun updateTariffInformation(
        @RequestBody request: UpdateProductTariffInformationRequest,
    ): UpdateProductTariffInformationResponse {
        return UpdateTariffInformation(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun UpdateTariffInformation(
        request: UpdateProductTariffInformationRequest,
    ): UpdateProductTariffInformationResponse {
        return updateTariffInformationApiHelper.updateTariffInformation(request)
    }

    internal object UpdateProductTariffInformationRequestMetadataComputer :
        MetadataComputer<UpdateProductTariffInformationRequest> by MetadataComputer.simple({ message ->
            RecordedMetadata(
                optionCount = message.tariffInformationByProductToken.values.sumOf {
                    it.tariffInformationByOptionToken.size
                },
            )
        })

    internal object UpdateProductTariffInformationResponseMetadataComputer :
        MetadataComputer<UpdateProductTariffInformationResponse> by MetadataComputer.simple({ message ->
            RecordedMetadata(
                optionCount = message.products.sumOf { it.options.size },
            )
        })
}
