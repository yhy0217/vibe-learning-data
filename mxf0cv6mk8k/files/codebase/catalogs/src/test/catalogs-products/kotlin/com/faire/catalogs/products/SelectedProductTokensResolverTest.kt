package com.faire.catalogs.products

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper
import com.faire.catalogs.products.endpoint.SelectedProductTokensResolver
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductSelection
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductTokensAfterResult
import com.faire.catalogs.settings.CatalogsSearchSetting.ENABLE_PRODUCT_SELECTION_EXPORT_261217
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.ProductSelection
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class SelectedProductTokensResolverTest {
    private val brandToken = Token.generate<BRAND>()
    private val pickedProductToken = Token.generate<PRODUCT>()
    private val selection = ProductSelection(includedProductTokens = listOf(pickedProductToken.id))
    private val getBrandProductsApiHelper: GetBrandProductsApiHelper = mockk {
        every { buildInternalProductSelection(selection) } returns InternalProductSelection(
            groups = listOf(),
            includedProductTokens = setOf(pickedProductToken),
            excludedProductTokens = setOf(),
        )
    }
    private val brandProductsSearchService: BrandProductsSearchService = mockk()
    private val settings: Settings = mockk {
        every { get(brandToken, ENABLE_PRODUCT_SELECTION_EXPORT_261217) } returns true
    }
    private val resolver = SelectedProductTokensResolver(
        getBrandProductsApiHelper = getBrandProductsApiHelper,
        brandProductsSearchService = brandProductsSearchService,
        settings = settings,
    )

    @Test
    fun `reads the tokens of every page`() {
        val firstPage = List(2) { Token.generate<PRODUCT>() }
        val lastPage = listOf(Token.generate<PRODUCT>())
        val cursor = listOf(FieldValue.of("Mug"))
        every {
            brandProductsSearchService.getProductTokensAfter(match { it.searchAfter.isEmpty() })
        } returns ProductTokensAfterResult(productTokens = firstPage, nextSearchAfter = cursor)
        every {
            brandProductsSearchService.getProductTokensAfter(match { it.searchAfter == cursor })
        } returns ProductTokensAfterResult(productTokens = lastPage, nextSearchAfter = null)

        assertThat(resolver.getSelectedProductTokens(brandToken, selection)).isEqualTo(firstPage + lastPage)
    }

    @Test
    fun `lists a product found on two pages once`() {
        val movedProduct = Token.generate<PRODUCT>()
        val cursor = listOf(FieldValue.of("Mug"))
        every {
            brandProductsSearchService.getProductTokensAfter(match { it.searchAfter.isEmpty() })
        } returns ProductTokensAfterResult(productTokens = listOf(movedProduct), nextSearchAfter = cursor)
        every {
            brandProductsSearchService.getProductTokensAfter(match { it.searchAfter == cursor })
        } returns ProductTokensAfterResult(productTokens = listOf(movedProduct), nextSearchAfter = null)

        assertThat(resolver.getSelectedProductTokens(brandToken, selection)).containsExactly(movedProduct)
    }

    @Test
    fun `rejects a selection of more than 10,000 products`() {
        every { brandProductsSearchService.getProductTokensAfter(any()) } returns ProductTokensAfterResult(
            productTokens = List(SelectedProductTokensResolver.MAX_SELECTED_PRODUCTS + 1) { Token.generate() },
            nextSearchAfter = null,
        )

        assertThatThrownBy { resolver.getSelectedProductTokens(brandToken, selection) }
            .isBadRequest("selection must not have more than ${SelectedProductTokensResolver.MAX_SELECTED_PRODUCTS} products")
    }

    @Test
    fun `rejects a selection while exporting selections is turned off`() {
        every { settings.get(brandToken, ENABLE_PRODUCT_SELECTION_EXPORT_261217) } returns false

        assertThatThrownBy { resolver.getSelectedProductTokens(brandToken, selection) }
            .isForbidden("Exporting a product selection is turned off")
    }
}
