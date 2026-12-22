package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.api.isUnauthorized
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.getOptionInventories
import com.faire.catalogs.test.inventory.getOptionInventoriesByTokens
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.inventory.updateOnHandInventoryForProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.InventoryQuantity.Type
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsProductInventoryApiTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var brandUser: BrandUserTester

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `brand can fetch product option inventories with distinct products`() {
        val products = (0..9).map { idx ->
            productBuilderProvider.get()
                .setName("p$idx")
                .build(brand)
        }.sortedBy { it.name }
        val chunkedList = products.chunked(3)

        var request: GetOptionInventoriesRequest? = GetOptionInventoriesRequest(RequestPaginationData(1, 3))
        for (index in chunkedList.indices) {
            with(brandUser.getOptionInventories(request!!)) {
                val pageData = this.paginationData
                val options = this.options
                request = this.nextRequest
                assertThat(options.map { it.productToken }).containsExactlyElementsOf(chunkedList[index].map { it.token })
                assertThat(pageData?.pageCount).isEqualTo(4)
                assertThat(pageData?.totalResults).isEqualTo(10)
            }
        }
        assertThat(request).isNull()

        // throw exceptions when request is invalid
        request = GetOptionInventoriesRequest(RequestPaginationData(0, 3))
        assertThatThrownBy { brandUser.getOptionInventories(request!!) }.isBadRequest()

        // return empty response if request a page beyond the upper bound
        request = GetOptionInventoriesRequest(RequestPaginationData(10, 3))
        assertThat(brandUser.getOptionInventories(request).options).isEmpty()
    }

    @Test
    fun `get inventories by token throws unauthorized for product option not owned by brand`() {
        val productOptionToken = productBuilderProvider.get().build(brand).getDefaultOption().token!!
        val otherBrand = brandBuilderProvider.get().build()
        val otherProductOptionToken = productBuilderProvider.get().build(otherBrand).getDefaultOption().token!!

        assertThatThrownBy {
            brandUser.getOptionInventoriesByTokens(productOptionToken, otherProductOptionToken)
        }.isUnauthorized()
    }

    @Test
    fun `get inventories by token gets on hand inventory`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val productOptionToken = product.getDefaultOption().token!!

        val productWithOptions = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(10_00L)
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                    ProductVariation("color", "green"),
                ),
            )
            .build(brand)

        val redOptionToken = productWithOptions.options.single { it.name == "red" }.token!!
        val blueOptionToken = productWithOptions.options.single { it.name == "blue" }.token!!
        val greenOptionToken = productWithOptions.options.single { it.name == "green" }.token!!

        brandUser.updateOnHandInventories(mapOf(productOptionToken to 30L))
        brandUser.updateOnHandInventoryForProduct(
            productWithOptions,
            mapOf("red" to 20L, "blue" to 10L, "green" to null),
        )

        with(
            brandUser.getOptionInventoriesByTokens(
                productOptionToken,
                redOptionToken,
                greenOptionToken,
            ),
        ) {
            assertThat(this).hasSize(3)
            assertThat(getValue(productOptionToken).onHandQuantity!!.quantity).isEqualTo(30)
            assertThat(getValue(redOptionToken).onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(getValue(greenOptionToken).onHandQuantity!!.type).isEqualTo(Type.UNTRACKED)
        }
    }
}
