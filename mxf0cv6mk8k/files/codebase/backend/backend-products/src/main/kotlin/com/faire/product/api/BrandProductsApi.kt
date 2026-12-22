// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.api

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.Docs
import com.faire.api.requireRequest
import com.faire.brand.BrandReducedTaxRateManager
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fromProto
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.toPagination
import com.faire.core.validateAndFillDefaults
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.EligibleBrandProductSearcher
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.GetAvailableReducedTaxRatesResponse
import com.faire.proto.data.SearchBrandProductsThatCanBeAddedToAnOrderRequest
import com.faire.proto.data.SearchBrandProductsThatCanBeAddedToAnOrderResponse
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.data.SuggestProductRecommendationsRequest
import com.faire.proto.data.SuggestProductRecommendationsResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.settings.TaxSetting.ENABLE_REDUCED_RATES_FOR_PRODUCTS_220315
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Consumes
import javax.ws.rs.GET
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType.APPLICATION_JSON

@Singleton
@Path("/api/brand/products")
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandProductsApi @Inject constructor(
    private val eligibleBrandProductSearcher: EligibleBrandProductSearcher,
    private val brandReducedRateManager: BrandReducedTaxRateManager,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val catalogsServiceClient: CatalogsServiceClient,
    realMarketplaceArrangementApi: RealMarketplaceArrangementApi,
) : MarketplaceArrangementApi by realMarketplaceArrangementApi {

    @Docs(
        """
        Brand endpoint specifically for brands to search for products they can add to an order while editing orders. 
        Ensures that the price that is added is the price the retailer would have paid if they had bought directly
        off the marketplace and that the prices are rendered in the currency of the brand order.
      """,
    )
    @POST
    @Path("/search-products-to-add-to-an-order")
    @Produces(APPLICATION_JSON)
    @Consumes(APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
    @EndpointPriority(priority = Priority.LOW)
    @DoNotLogRequest
    fun searchBrandProductsThatCanBeAddedToAnOrder(
        request: SearchBrandProductsThatCanBeAddedToAnOrderRequest,
    ): SearchBrandProductsThatCanBeAddedToAnOrderResponse {
        requireRequest(request.preorderFilter != null) { "preorderFilter is required" }

        requireRequest(request.editedBrandOrderToken != null) {
            "This endpoint should only be called when searching for products to edit an order"
        }

        // Results are scoped to the session brand's own products (including not-for-sale ones), so there's no leakage
        val brandToken = sessionDataProvider.get()?.brandToken
            ?: throw unauthorized("Only brands can access this endpoint")

        val paginationData = request.paginationData.validateAndFillDefaults(defaultPageSize = 10L)
        val shippingWindow = request.preorderShippingWindow?.fromProto()

        val paginatedResults = eligibleBrandProductSearcher.searchEligibleProductsForAddingToAnEditedOrder(
            brandToken = brandToken,
            query = request.query,
            preorderFilter = request.preorderFilter!!,
            shippingWindow = shippingWindow,
            pageNumber = paginationData.pageNumber!!,
            pageSize = paginationData.pageSize!!,
            editedBrandOrderToken = request.editedBrandOrderToken!!.toToken(),
        )

        return SearchBrandProductsThatCanBeAddedToAnOrderResponse(
            paginationData = paginationData.toPagination(totalResults = paginatedResults.totalCount),
            results = paginatedResults.results,
        )
    }

    @Docs(
        """
    Brand endpoint that allows brands to search their own products that are eligible to be added either to:
    * an existing brand order in the Edit Order feature
    * a new or existing brand invoice in the Invoice Tool feature
    * product collections of type STARTER on the Product Collections page
    Basically this is a search my products endpoint with some extra restrictions of what products can be bundled
    together in the same brand order, namely regarding preorders and shipping window restrictions.
  """,
    )
    @POST
    @Path("/search-eligible")
    @Produces(APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Consumes(APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
    @EndpointPriority(priority = Priority.LOW)
    @DoNotLogRequest
    fun searchEligibleProducts(request: SearchEligibleProductsRequest): SearchEligibleProductsResponse =
        catalogsServiceClient.searchEligibleProductsExternal(request)

    @Docs(
        """
    See searchEligibleProducts. This is the same but returns a single product by token or gtin.
  """,
    )
    @POST
    @Path("/find-eligible")
    @Produces(APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Consumes(APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
    @EndpointPriority(priority = Priority.LOW)
    @LogRequest
    fun findEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse {
        return catalogsServiceClient.findEligibleProduct(request)
    }

    @POST
    @Path("/{brand_token}/suggestProductRecommendations")
    @Produces(APPLICATION_JSON)
    @Consumes(APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
    @EndpointPriority(priority = Priority.EXTRA_LOW)
    @LogRequest
    fun suggestProductRecommendations(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        request: SuggestProductRecommendationsRequest,
    ): SuggestProductRecommendationsResponse {
        sessionDataProvider.getOrThrow().checkEmployeeOrUserOf(brandToken)

        val preorderFilter = request.preorderFilter ?: throw badRequest("preorderFilter is required")
        val shippingWindow = request.preorderShippingWindow?.fromProto()

        return eligibleBrandProductSearcher.getSuggestedRecommendations(
            brandToken = brandToken,
            excludeProductTokens = request.excludeProductTokens.map { it.toToken() },
            preorderFilter = preorderFilter,
            shippingWindow = shippingWindow,
        )
    }

    @TagProductArea(ProductArea.TAXES)
    @GET
    @Path("/available_reduced_tax_rates")
    @Produces(APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.LOW)
    fun getAvailableReducedTaxRates(): GetAvailableReducedTaxRatesResponse {
        val userSession = sessionDataProvider.getOrThrow()
        val brandToken = userSession.brandToken ?: userSession.editingAsBrandToken
        if (brandToken == null || !userSession.isEmployeeOrUserOf(brandToken)) {
            return GetAvailableReducedTaxRatesResponse(showReducedRateSection = false)
        }

        val brandCountry = brandReducedRateManager.getApplicableTaxCountryForBrand(brandToken)
        val standardTaxRate = brandReducedRateManager.getStandardRateForCountry(brandCountry)
        val reducedTaxRates = brandReducedRateManager.getReducedRatesForBrand(brandToken)

        return GetAvailableReducedTaxRatesResponse(
            country = brandCountry.iso3166alpha3,
            standardRate = standardTaxRate,
            reducedRates = reducedTaxRates.map { reducedTaxRate -> reducedTaxRate.rate },
            showReducedRateSection = settings.get(brandCountry, ENABLE_REDUCED_RATES_FOR_PRODUCTS_220315),
        )
    }
}
