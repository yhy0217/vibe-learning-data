// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.api

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.DarkReads
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.BackInStockSubscriber
import com.faire.product.ProductOwnershipChecker
import com.faire.product.ProductVariationHelper
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.RecordedMetadata
import com.faire.product.toProductVariationMap
import com.faire.proto.data.BulkUpdateProductLifecycleStateRequest
import com.faire.proto.data.BulkUpdateProductLifecycleStateResponse
import com.faire.proto.data.GetDefaultProductVariationsResponse
import com.faire.proto.data.Product
import com.faire.proto.data.SubscribedBackInStockResponse
import com.faire.proto.data.UpdateProductTariffInformationRequest
import com.faire.proto.data.UserRole
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit
import javax.ws.rs.Consumes
import javax.ws.rs.DELETE
import javax.ws.rs.GET
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.QueryParam
import javax.ws.rs.core.MediaType
import javax.ws.rs.core.Response

@Singleton
@Path("/api/product")
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductApi @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val backInStockSubscriber: BackInStockSubscriber,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val bulkUpdateProductLifecycleStateHelper: BulkUpdateProductLifecycleStateHelper,
    private val productVariationHelper: ProductVariationHelper,
    realProductMessengerPreviewApi: RealProductMessengerPreviewApi,
    realProductContextPanelApi: RealProductContextPanelApi,
    realProductReviewsApi: RealProductReviewsApi,
    realProductBrandReviewsSummaryApi: RealProductBrandReviewsSummaryApi,
    realProductLegacyReviewsSummaryApi: RealProductLegacyReviewsSummaryApi,
    realProductTaxonomyAttributeValuesApi: RealProductTaxonomyAttributeValuesApi,
    realRearrangeProductsApi: RealRearrangeProductsApi,
    realProductPromoMessagesApi: RealProductPromoMessagesApi,
) : ProductMessengerPreviewApi by realProductMessengerPreviewApi,
    ProductContextPanelApi by realProductContextPanelApi,
    ProductReviewsApi by realProductReviewsApi,
    ProductBrandReviewsSummaryApi by realProductBrandReviewsSummaryApi,
    ProductLegacyReviewsSummaryApi by realProductLegacyReviewsSummaryApi,
    ProductTaxonomyAttributeValuesApi by realProductTaxonomyAttributeValuesApi,
    RearrangeProductsApi by realRearrangeProductsApi,
    ProductPromoMessagesApi by realProductPromoMessagesApi {

    @POST
    @Path("/bulk-update-lifecycle-state/{brandToken}")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.CUSTOMER_SUPPORT, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.CRITICAL)
    @Deadline(1, TimeUnit.MINUTES)
    @LogRequest
    fun bulkUpdateProductLifecycleState(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        request: BulkUpdateProductLifecycleStateRequest,
    ): BulkUpdateProductLifecycleStateResponse {
        val productState = request.state ?: throw badRequest("Lifecycle State must be set")

        if (productState == Product.LifecycleState.SOFT_DELETED) {
            throw badRequest("Can not delete with this API. See /api/product/bulk-delete")
        }
        val productTokens = request.productTokens.map { it.toToken<PRODUCT>() }
        if (productTokens.isEmpty()) throw badRequest("Must provide product tokens")

        if (!productOwnershipChecker.areProductsOwnedByBrand(brandToken, productTokens)) {
            throw unauthorized()
        }

        val errors = bulkUpdateProductLifecycleStateHelper.bulkUpdateProductLifecycleState(
            brandToken = brandToken,
            productTokens = productTokens,
            productState = productState,
        )

        return BulkUpdateProductLifecycleStateResponse(
            errors = errors.mapKeys { it.key.id },
            productsUpdated = request.productTokens.size - errors.size,
        )
    }

    internal object UpdateProductTariffInformationRequestMetadataComputer :
        MetadataComputer<UpdateProductTariffInformationRequest> by MetadataComputer.simple({ message ->
            RecordedMetadata(
                optionCount = message.tariffInformationByProductToken.values.sumOf {
                    it.tariffInformationByOptionToken.size
                },
            )
        })

    /**
     * Creating notifications by product is deprecated. It's included here to provide a migration path for
     * mobile clients. Prefer creating by product option.
     */
    @POST
    @Path("/{item_token}/notify/{retailer_token}/back-in-stock")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @EndpointPriority(priority = Priority.CRITICAL)
    @TagProductArea(ProductArea.INVENTORY)
    @LogRequest
    fun notifyWhenBackInStock(
        @PathParam("item_token") itemToken: Token<*>,
        @PathParam("retailer_token") retailerToken: Token<RETAILER>,
    ): Response {
        val sessionData = sessionDataProvider.getOrThrow()
        sessionData.checkEmployeeOrUserOf(retailerToken)
        when (itemToken.type()) {
            TokenType.PRODUCT -> {
                backInStockSubscriber.watchProduct(
                    retailerToken = retailerToken,
                    userToken = sessionData.userToken!!,
                    productToken = itemToken as Token<PRODUCT>,
                )
            }

            TokenType.PRODUCT_OPTION -> {
                backInStockSubscriber.watchProductOption(
                    retailerToken = retailerToken,
                    userToken = sessionData.userToken!!,
                    productOptionToken = itemToken as Token<PRODUCT_OPTION>,
                )
            }

            else -> {
                throw badRequest("Item token must either be a product or a product option", "item_token")
            }
        }

        return Response.status(200).build()
    }

    /**
     * Only support deleting notifications by product option, since notifications by product are
     * deprecated and scheduled to be removed entirely
     */
    @DELETE
    @Path("/{product_option_token}/notify/{retailer_token}/back-in-stock")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @EndpointPriority(priority = Priority.CRITICAL)
    @TagProductArea(ProductArea.INVENTORY)
    fun deleteBackInStockNotification(
        @PathParam("product_option_token") productOptionToken: Token<PRODUCT_OPTION>,
        @PathParam("retailer_token") retailerToken: Token<RETAILER>,
    ): Response {
        val sessionData = sessionDataProvider.getOrThrow()
        sessionData.checkEmployeeOrUserOf(retailerToken)

        backInStockSubscriber.unwatchProductOption(
            retailerToken = retailerToken,
            userToken = sessionData.userToken!!,
            productOptionToken = productOptionToken,
        )

        return Response.status(200).build()
    }

    @GET
    @Path("/subscribed/{retailer_token}/back-in-stock")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_VIEW_BACK_IN_STOCK])
    @EndpointPriority(priority = Priority.LOW)
    @DarkReads
    @MonitorLatency
    @TagProductArea(ProductArea.INVENTORY)
    fun getSubscribedBackInStock(
        @QueryParam("product_option_tokens") productOptionTokens: List<Token<PRODUCT_OPTION>>,
        @PathParam("retailer_token") retailerToken: Token<RETAILER>,
    ): SubscribedBackInStockResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        sessionData.checkEmployeeOrUserOf(retailerToken)

        if (productOptionTokens.size > 80) {
            throw badRequest("Too many product option tokens.")
        }
        return SubscribedBackInStockResponse(
            productOptionTokens = backInStockSubscriber.getProductOptionsWithExistingSubscription(
                retailerToken = retailerToken,
                userToken = sessionData.userToken!!,
                productOptionTokens = productOptionTokens.toSet(),
            ).toList(),
        )
    }

    @GET
    @Path("/variation/defaults")
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @EndpointPriority(priority = Priority.NORMAL)
    @TagProductArea(ProductArea.PRODUCTS)
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun getDefaultProductVariations(
        @QueryParam("taxonomy_type_token") taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    ): GetDefaultProductVariationsResponse {
        val response = productVariationHelper.getDefaultProductVariations(taxonomyTypeToken)
        return GetDefaultProductVariationsResponse(
            defaultVariations = response.toProductVariationMap(),
            defaultVariationMap = response,
        )
    }
}
