package com.faire.catalogs.client.fake

import com.faire.catalogs.client.RequestProtosConversionExtensions.toMinimalProductProto
import com.faire.catalogs.client.fake.taxonomy.TaxonomyAttributeValueProvider
import com.faire.catalogs.products.getProductCustomizationsByProduct
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.getProducts
import com.faire.catalogs.products.singleVariationMapOrNull
import com.faire.catalogs.products.taxonomy.getProductTaxonomyAttributeValueForProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceListProductsBlockingServer
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.catalogs.test.toProductCustomization
import com.faire.common.associateFilterNotNullValues
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.time.Clock
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceListProductsBlockingServer @Inject internal constructor(
    private val clock: Clock,
    private val serviceEventFixture: ServiceEventFixture,
    private val gson: Gson,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val taxonomyAttributeValueProvider: TaxonomyAttributeValueProvider,
) : CatalogsRPCServiceListProductsBlockingServer {

    /**
     * Features missing from the fake implementation (feel free to add):
     * - pagination
     */
    override fun ListProducts(request: ListProductsRequest): ListProductsResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::ListProducts, request)
        val pageToken = getEffectivePageToken(request)
        val brandToken = pageToken.brandToken
        val requestedTokens = pageToken.productTokens
        val pageSize = pageToken.pageSize
        val page = pageToken.page

        val productsForBrand = serviceEventFixture.getProducts(brandToken!!.toToken())
        val productEvents = if (requestedTokens.isEmpty()) {
            productsForBrand
        } else {
            productsForBrand.filter { it.token.id in requestedTokens }
        }

        val productEventsForThisPage = productEvents
            .drop((page - 1) * pageSize)
            .take(pageSize)

        val nextPageToken = gson.toJson(
            PageToken(
                brandToken = request.brandToken,
                pageSize = pageSize,
                page = page + 1,
                productTokens = requestedTokens,
            ),
        ).takeIf { productEvents.size > page * pageSize }

        val optionsByProduct = productEventsForThisPage.associate { productEvent ->
            productEvent.token to serviceEventFixture.getProductOptionsByProduct(productEvent.token)
        }

        val variationMapByProduct = productEventsForThisPage.associateFilterNotNullValues { productEvent ->
            productEvent.token to serviceEventFixture.singleVariationMapOrNull(productEvent.token)
        }

        val customizationsByProduct = productEventsForThisPage.associate { productEvent ->
            productEvent.token to serviceEventFixture.getProductCustomizationsByProduct(productEvent.token)
                .map { it.toProductCustomization() }
        }

        val attributeValuesByProduct = productEventsForThisPage.associate { productEvent ->
            productEvent.token to hydrateAttributeValues(
                events = serviceEventFixture.getProductTaxonomyAttributeValueForProduct(productEvent.token),
                taxonomyAttributeValueProvider = taxonomyAttributeValueProvider,
            )
        }

        val now = clock.currentDateTime()
        return ListProductsResponse(
            products = productEventsForThisPage
                .filter { it.token in variationMapByProduct }
                .map { productEvent ->
                    productEvent.toMinimalProductProto(
                        now = now,
                        options = optionsByProduct.getValue(productEvent.token),
                        variationMap = variationMapByProduct.getValue(productEvent.token),
                        customizations = customizationsByProduct.getValue(productEvent.token),
                        attributeValues = attributeValuesByProduct.getValue(productEvent.token),
                    )
                },
            nextPageToken = nextPageToken,
        )
    }

    private fun getEffectivePageToken(
        request: ListProductsRequest,
    ): PageToken {
        return if (request.pageToken != null) {
            gson.fromJson(request.pageToken, PageToken::class.java)
        } else {
            PageToken(
                brandToken = request.brandToken,
                pageSize = request.pageSize?.coerceIn(1, 250) ?: 50,
                page = 1,
                productTokens = request.productTokens,
            )
        }
    }

    /**
     * Note: this may be incomplete compared to the real implementation. Feel free to add missing fields.
     */
    private data class PageToken(
        val brandToken: String?,
        val pageSize: Int,
        val page: Int,
        // Empty set means no filtering by product tokens.
        val productTokens: List<String>,
    )
}
