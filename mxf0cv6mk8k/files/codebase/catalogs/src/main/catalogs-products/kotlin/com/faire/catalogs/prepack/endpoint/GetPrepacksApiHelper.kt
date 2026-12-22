package com.faire.catalogs.prepack.endpoint

import com.faire.api.requireRequest
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.GetPrepacksResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Implementation for the GetPrepacksAction API such that it can be shared between BE and catalogs. After the catalogs
 * migration completes, this class will be collapsed into the API layer implementation.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class GetPrepacksApiHelper @Inject constructor(
    private val transactor: Transactor,
    private val productApiAuthorizationHelper: ProductApiAuthorizationHelper,
    private val wireAdapter: WireAdapter,
) {
    fun getPrepacks(
        request: GetPrepacksRequest,
    ): GetPrepacksResponse {
        requireRequest(request.productToken != null) {
            "productToken must be provided"
        }
        requireRequest(request.brandToken != null) {
            "brandToken must be provided"
        }

        val productToken = request.productToken!!.toToken<PRODUCT>()
        productApiAuthorizationHelper.checkCallerAccessToProducts(
            productTokens = setOf(productToken),
            brandToken = request.brandToken!!.toToken(),
        )

        val prepacks = transactor.callPrimaryReadOnly { session ->
            val prepacks = if (request.prepackToken != null) {
                listOfNotNull(
                    ProductCollectionQueries.findPrepackByTokenAndBrandTokenAndProductToken(
                        session,
                        request.prepackToken!!.toToken(),
                        request.brandToken!!.toToken(),
                        request.productToken!!.toToken(),
                    ),
                )
            } else {
                ProductCollectionQueries.findPrePacksByProductTokens(
                    session = session,
                    productTokens = setOf(request.productToken!!.toToken()),
                    states = listOf(
                        ProductCollection.State.PUBLISHED,
                        ProductCollection.State.DRAFT,
                    ),
                ).toList()
            }

            prepacks.map { wireAdapter.toWire(it) }
        }

        return GetPrepacksResponse(
            prepacks = prepacks,
        )
    }
}
