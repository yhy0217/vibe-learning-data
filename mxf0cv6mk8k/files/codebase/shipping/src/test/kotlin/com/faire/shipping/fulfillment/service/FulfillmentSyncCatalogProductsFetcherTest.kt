package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncCatalogProductsFetcherTest {
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val fetcher = FulfillmentSyncCatalogProductsFetcher(catalogsServiceClient)
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `pages through all products for a brand`() {
        val firstPageToken = Token.generate<PRODUCT>()
        val secondPageToken = Token.generate<PRODUCT>()
        val listProductsRequests = mutableListOf<ListProductsRequest>()
        every { catalogsServiceClient.listProducts(any()) } answers {
            val request = firstArg<ListProductsRequest>()
            listProductsRequests.add(request)
            if (request.pageToken == null) {
                ListProductsResponse(
                    products = listOf(Product(token = firstPageToken.id)),
                    nextPageToken = "page-2",
                )
            } else {
                ListProductsResponse(products = listOf(Product(token = secondPageToken.id)))
            }
        }

        assertThat(
            fetcher.fetchNonDeletedForBrand(brandToken.id).map { it.token },
        ).containsExactly(firstPageToken.id, secondPageToken.id)
        assertThat(listProductsRequests).hasSize(2)
        assertThat(listProductsRequests[0].pageSize).isEqualTo(250)
        assertThat(listProductsRequests[0].pageToken).isNull()
        assertThat(listProductsRequests[1].pageToken).isEqualTo("page-2")
    }

    @Test
    fun `drops soft-deleted products`() {
        val liveProductToken = Token.generate<PRODUCT>()
        val deletedProductToken = Token.generate<PRODUCT>()
        every { catalogsServiceClient.listProducts(any()) } returns ListProductsResponse(
            products = listOf(
                Product(token = liveProductToken.id),
                Product(token = deletedProductToken.id, lifecycleState = LifecycleState.SOFT_DELETED),
            ),
        )

        assertThat(
            fetcher.fetchNonDeletedForBrand(brandToken.id).map { it.token },
        ).containsExactly(liveProductToken.id)
    }
}
