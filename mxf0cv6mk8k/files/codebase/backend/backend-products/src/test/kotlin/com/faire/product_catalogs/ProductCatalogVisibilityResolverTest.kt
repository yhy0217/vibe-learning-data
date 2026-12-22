package com.faire.product_catalogs

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CATALOG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCatalog.State
import com.faire.proto.data.ProductCatalog.State.DELETED
import com.faire.proto.data.ProductCatalog.State.PUBLISHED
import com.faire.proto.data.ProductCatalog.State.UNPUBLISHED
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductCatalogVisibilityResolverTest {
    private val catalogToken = Token.generate<PRODUCT_CATALOG>()

    @Test
    fun `throws not found for deleted catalogs`() {
        assertHidden(catalogState = DELETED, isOwnerOrEmployee = true)
    }

    @Test
    fun `throws not found for unpublished catalogs when caller is not owner or employee`() {
        assertHidden(catalogState = UNPUBLISHED, isOwnerOrEmployee = false)
    }

    @Test
    fun `allows unpublished catalogs for owner or employee`() {
        assertVisible(catalogState = UNPUBLISHED, isOwnerOrEmployee = true)
    }

    @Test
    fun `allows published catalogs for non owners`() {
        assertVisible(catalogState = PUBLISHED, isOwnerOrEmployee = false)
    }

    @Test
    fun `throws not found when linked brand video is hidden for non owners`() {
        assertHidden(
            catalogState = PUBLISHED,
            isOwnerOrEmployee = false,
            isLinkedBrandVideoVisible = false,
        )
    }

    @Test
    fun `throws not found when linked brand video is hidden even for owner`() {
        assertHidden(
            catalogState = PUBLISHED,
            isOwnerOrEmployee = true,
            isLinkedBrandVideoVisible = false,
        )
    }

    private fun assertVisible(
        catalogState: State,
        isOwnerOrEmployee: Boolean,
        isLinkedBrandVideoVisible: Boolean = true,
    ) {
        assertThatCode {
            ProductCatalogVisibilityResolver.checkVisible(
                catalogState = catalogState,
                catalogToken = catalogToken,
                isOwnerOrEmployee = isOwnerOrEmployee,
                isLinkedBrandVideoVisible = isLinkedBrandVideoVisible,
            )
        }.doesNotThrowAnyException()
    }

    private fun assertHidden(
        catalogState: State,
        isOwnerOrEmployee: Boolean,
        isLinkedBrandVideoVisible: Boolean = true,
    ) {
        assertThatThrownBy {
            ProductCatalogVisibilityResolver.checkVisible(
                catalogState = catalogState,
                catalogToken = catalogToken,
                isOwnerOrEmployee = isOwnerOrEmployee,
                isLinkedBrandVideoVisible = isLinkedBrandVideoVisible,
            )
        }.isNotFound()
            .hasFieldOrPropertyWithValue("error.entityToken", catalogToken.id)
    }
}
