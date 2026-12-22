package com.faire.layout.brand_page.shared.brand_page_navigation.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PRODUCT_RESULTS
import com.faire.layout.services.BrandPageNavigationNode.NodeType.SDUI
import com.faire.proto.data.BrandPageCategoryNavigationNode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageNavigationNodeMapperTest {
    // C2 -> C3 -> C4 so we can prove desktop maps the full subtree.
    private val source = BrandPageCategoryNavigationNode(
        filterKey = "category:women|apparel_2",
        displayName = "Apparel",
        productCount = 7L,
        children = listOf(
            BrandPageCategoryNavigationNode(
                filterKey = "category:women|apparel_2|jeans",
                displayName = "Jeans",
                productCount = 4L,
                children = listOf(
                    BrandPageCategoryNavigationNode(
                        filterKey = "category:women|apparel_2|jeans|taxonomy_type:Skinny",
                        displayName = "Skinny",
                        productCount = 1L,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `maps node fields and includes the full child subtree`() {
        val node = BrandPageNavigationNodeMapper.toNode(source, renderAsShortcut = true, useSduiNodeType = false)

        assertThat(node.key).isEqualTo("category:women|apparel_2")
        assertThat(node.displayName).isEqualTo("Apparel")
        assertThat(node.nodeType).isEqualTo(PRODUCT_RESULTS)
        assertThat(node.isFilterable).isTrue()
        assertThat(node.resultCountText).isEqualTo("7")
        // The mapped node takes the supplied value; descendants are always false.
        assertThat(node.renderAsShortcut).isTrue()

        val c3 = node.children.single()
        assertThat(c3.key).isEqualTo("category:women|apparel_2|jeans")
        assertThat(c3.resultCountText).isEqualTo("4")
        assertThat(c3.nodeType).isEqualTo(PRODUCT_RESULTS)
        assertThat(c3.isFilterable).isTrue()
        assertThat(c3.renderAsShortcut).isFalse()

        // Full subtree: the C4 grandchild is included too.
        val c4 = c3.children.single()
        assertThat(c4.key).isEqualTo("category:women|apparel_2|jeans|taxonomy_type:Skinny")
        assertThat(c4.resultCountText).isEqualTo("1")
        assertThat(c4.renderAsShortcut).isFalse()
    }

    @Test
    fun `emits SDUI node type across the full subtree when useSduiNodeType is true`() {
        val node = BrandPageNavigationNodeMapper.toNode(source, renderAsShortcut = true, useSduiNodeType = true)

        val c3 = node.children.single()
        val c4 = c3.children.single()
        assertThat(listOf(node.nodeType, c3.nodeType, c4.nodeType)).containsOnly(SDUI)
    }

    @Test
    fun `keeps key filterKey and other fields identical regardless of node type`() {
        val productResults =
            BrandPageNavigationNodeMapper.toNode(source, renderAsShortcut = true, useSduiNodeType = false)
        val sdui = BrandPageNavigationNodeMapper.toNode(source, renderAsShortcut = true, useSduiNodeType = true)

        with(sdui) {
            assertThat(key).isEqualTo(productResults.key)
            assertThat(isFilterable).isEqualTo(productResults.isFilterable)
            assertThat(resultCountText).isEqualTo(productResults.resultCountText)
            assertThat(renderAsShortcut).isEqualTo(productResults.renderAsShortcut)
            assertThat(children.map { it.key }).isEqualTo(productResults.children.map { it.key })
        }
    }
}
