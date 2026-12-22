package com.faire.layout

import com.faire.category.CategoryTree
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Category
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ShowroomPageHelperTest {

    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactory = mockk<UrlFactory>()
    private val navigationTree = mockk<CategoryTree>()

    private val helper = ShowroomPageHelper(urlFactoryBuilderProvider)

    @BeforeEach
    fun setUp() {
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
    }

    @Test
    fun `getShowroomCategoryPageUrl returns null for empty path`() {
        val node = Category(pathIdentifier = "women")
        every { navigationTree.findPathCategoriesByPathIdentifier("women") } returns listOf()
        every { urlFactory.getCategoryPageUrl(categoryUrlIds = listOf()) } returns null

        val result = helper.getShowroomCategoryPageUrl(node, navigationTree)

        assertThat(result).isNull()
    }

    @Test
    fun `getShowroomCategoryPageUrl builds c1 path for single-segment category`() {
        val node = Category(pathIdentifier = "women")
        val c1 = Category(urlId = "women")
        every { navigationTree.findPathCategoriesByPathIdentifier("women") } returns listOf(c1)
        every { urlFactory.getCategoryPageUrl(categoryUrlIds = listOf("women")) } returns
            "https://www.faire.com/category/women".toHttpUrl()

        val result = helper.getShowroomCategoryPageUrl(node, navigationTree)

        assertThat(result).isEqualTo("/category/women")
    }

    @Test
    fun `getShowroomCategoryPageUrl builds subcategory path for c2 category`() {
        val node = Category(pathIdentifier = "women|apparel_2")
        val c1 = Category(urlId = "women")
        val c2 = Category(urlId = "apparel")
        every { navigationTree.findPathCategoriesByPathIdentifier("women|apparel_2") } returns listOf(c1, c2)
        every { urlFactory.getCategoryPageUrl(categoryUrlIds = listOf("women", "apparel")) } returns
            "https://www.faire.com/category/women/subcategory/apparel".toHttpUrl()

        val result = helper.getShowroomCategoryPageUrl(node, navigationTree)

        assertThat(result).isEqualTo("/category/women/subcategory/apparel")
    }

    @Test
    fun `getShowroomCategoryPageUrl includes all segments for c4 category`() {
        val node = Category(pathIdentifier = "women|apparel_2|jeans|slim_fit")
        val c1 = Category(urlId = "women")
        val c2 = Category(urlId = "apparel")
        val c3 = Category(urlId = "jeans")
        val c4 = Category(urlId = "slim_fit")
        every { navigationTree.findPathCategoriesByPathIdentifier("women|apparel_2|jeans|slim_fit") } returns
            listOf(c1, c2, c3, c4)
        every { urlFactory.getCategoryPageUrl(categoryUrlIds = listOf("women", "apparel", "jeans", "slim_fit")) } returns
            "https://www.faire.com/category/women/subcategory/apparel/jeans/slim_fit".toHttpUrl()

        val result = helper.getShowroomCategoryPageUrl(node, navigationTree)

        assertThat(result).isEqualTo("/category/women/subcategory/apparel/jeans/slim_fit")
    }
}
