package com.faire.catalogs.brand_product_tags

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.catalogs.settings.BrandProductTagSettings.MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class BrandProductTagManagerTest {
    @MiskTestModule
    private val module = CatalogsBuildersComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandProductTagManager: BrandProductTagManager

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `creates a tag and associates it with the product`() {
        val newBrandProductTag = brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("new_tag"),
        ).single()

        assertThat(newBrandProductTag.name).isEqualTo("new_tag")
        assertThat(associatedTagNames(product.token!!.toToken())).containsExactly("new_tag")
    }

    @Test
    fun `reuses the same tag name across different products for the same brand`() {
        val tagName = "first-tag"
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf(tagName),
        )

        val product2 = productBuilderProvider.get().build(brand)
        brandProductTagManager.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf(tagName),
        )

        assertThat(associatedTagNames(product2.token!!.toToken())).containsExactly(tagName)
    }

    @Test
    fun `different brands don't collide on the same tag name`() {
        val sameTagName = "same-tag"
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf(sameTagName),
        )

        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2)
        brandProductTagManager.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            brandToken = brand2.token,
            tagNames = listOf(sameTagName),
        )

        assertThat(associatedTagNames(product.token!!.toToken())).containsExactly(sameTagName)
        assertThat(associatedTagNames(product2.token!!.toToken(), brandToken = brand2.token))
            .containsExactly(sameTagName)
    }

    @Test
    fun `reuses a soft-deleted tag when recreating it`() {
        val tagName = "first-tag"
        val createdTag = brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf(tagName),
        ).single()

        brandProductTagManager.deleteBrandProductTag(
            productToken = product.token!!.toToken(),
            brandProductTagToken = createdTag.token!!.toToken(),
        )
        assertThat(associatedTagNames(product.token!!.toToken())).isEmpty()

        val recreatedTag = brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf(tagName),
        ).single()

        assertThat(recreatedTag.token).isEqualTo(createdTag.token)
        assertThat(associatedTagNames(product.token!!.toToken())).containsExactly(tagName)
    }

    @Test
    fun `rejects a blank tag name`() {
        assertThatThrownBy {
            brandProductTagManager.createBrandProductTag(
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                tagNames = listOf(""),
            )
        }.isBadRequest("Tag name must not be blank or null")
    }

    @Test
    fun `deduplicates repeated tag names in a single request`() {
        val tagName = "first-tag"
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf(tagName, tagName, tagName, tagName),
        )

        assertThat(associatedTagNames(product.token!!.toToken())).containsExactly(tagName)
    }

    @Test
    fun `ensureBrandProductTagsExist accepts more unique names than the per-product cap`() {
        withMaxTagsPerProduct(2) {
            val tagNames = setOf("one", "two", "three")

            brandProductTagManager.ensureBrandProductTagsExist(
                brandToken = brand.token,
                tagNames = tagNames,
            )

            assertThat(
                brandProductTagManager.getAllBrandProductTags(
                    brandToken = brand.token,
                    page = 1,
                    pageSize = tagNames.size,
                    query = null,
                ).results.map { it.name },
            ).containsExactlyInAnyOrderElementsOf(tagNames)
        }
    }

    @Test
    fun `setBrandProductTags rejects more tags than the per-product cap`() {
        withMaxTagsPerProduct(2) {
            assertThatThrownBy {
                brandProductTagManager.setBrandProductTags(
                    productToken = product.token!!.toToken(),
                    brandToken = brand.token,
                    tagNames = listOf("one", "two", "three"),
                )
            }.isBadRequest("Cannot specify more than 2 tags")
        }
    }

    @Test
    fun `setBrandProductTags applies the per-product cap after collapsing duplicate names`() {
        withMaxTagsPerProduct(2) {
            brandProductTagManager.setBrandProductTags(
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                tagNames = listOf("one", "one", "two"),
            )

            assertThat(associatedTagNames(product.token!!.toToken())).containsExactlyInAnyOrder("one", "two")
        }
    }

    @Test
    fun `setBrandProductTags collapses names that differ only by case`() {
        withMaxTagsPerProduct(2) {
            brandProductTagManager.setBrandProductTags(
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                tagNames = listOf("Summer", "summer", "two"),
            )

            assertThat(associatedTagNames(product.token!!.toToken())).containsExactlyInAnyOrder("Summer", "two")
        }
    }

    @Test
    fun `setBrandProductTags reuses an existing tag when the requested name differs only by case`() {
        brandProductTagManager.setBrandProductTags(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("summer"),
        )

        brandProductTagManager.setBrandProductTags(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("Summer"),
        )

        assertThat(associatedTagNames(product.token!!.toToken())).containsExactly("summer")
    }

    @Test
    fun `getAllBrandProductTags rejects a blank query`() {
        assertThatThrownBy {
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 1,
                pageSize = 10,
                query = "",
            )
        }.isBadRequest("Query must not be blank")
    }

    @Test
    fun `getAllBrandProductTags only returns tags for the requested brand`() {
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("tag-1", "tag-2", "tag-3"),
        )

        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2)
        brandProductTagManager.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            brandToken = brand2.token,
            tagNames = listOf("tag-1", "tag-2"),
        )

        val brandTags = brandProductTagManager.getAllBrandProductTags(
            brandToken = brand.token,
            page = 1,
            pageSize = 20,
            query = null,
        ).results
        assertThat(brandTags).hasSize(3)
        assertThat(brandTags.map { it.brandToken }).allMatch { it == brand.token.id }

        val brand2Tags = brandProductTagManager.getAllBrandProductTags(
            brandToken = brand2.token,
            page = 1,
            pageSize = 20,
            query = null,
        ).results
        assertThat(brand2Tags).hasSize(2)
        assertThat(brand2Tags.map { it.brandToken }).allMatch { it == brand2.token.id }
    }

    @Test
    fun `getAllBrandProductTags handles pagination and query correctly`() {
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("tag-0-1", "tag-1-2", "tag-0-3", "tag-1-4", "tag-0-5", "tag-1-6"),
        )

        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 1,
                pageSize = 2,
                query = null,
            ).results,
        ).hasSize(2)

        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 2,
                pageSize = 2,
                query = null,
            ).results,
        ).hasSize(2)

        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 3,
                pageSize = 2,
                query = null,
            ).results,
        ).hasSize(2)

        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 4,
                pageSize = 2,
                query = null,
            ).results,
        ).isEmpty()

        // query for the first tag prefix, should return all tags starting with "tag-0" (tag-0-1, tag-0-3, tag-0-5)
        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 1,
                pageSize = 6,
                query = "tag-0",
            ).results,
        ).hasSize(3)

        // query to check for case insensitivity
        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 1,
                pageSize = 6,
                query = "Tag-0",
            ).results,
        ).hasSize(3)

        // query for a non-prefix substring, should return all tags containing "1" (tag-0-1, tag-1-2, tag-1-4, tag-1-6)
        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 1,
                pageSize = 6,
                query = "1",
            ).results,
        ).hasSize(4)
    }

    @Test
    fun `getAllBrandProductTags excludes tags already associated with excludeProduct`() {
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("tag-1", "tag-2"),
        )

        val product2 = productBuilderProvider.get().build(brand)
        brandProductTagManager.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("tag-1", "tag-2", "tag-3"),
        )

        val allTags = brandProductTagManager.getAllBrandProductTags(
            brandToken = brand.token,
            page = 1,
            pageSize = 20,
            query = null,
        ).results

        val tag1 = allTags.single { it.name == "tag-1" }
        val tag3 = allTags.single { it.name == "tag-3" }

        brandProductTagManager.deleteBrandProductTag(
            productToken = product.token!!.toToken(),
            brandProductTagToken = tag1.token!!.toToken(),
        )

        // only returns tags that are not assigned to product 1
        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 1,
                pageSize = 20,
                query = null,
                excludeProduct = product.token!!.toToken(),
            ).results,
        ).containsExactlyInAnyOrder(tag1, tag3)

        // does not return any tags since all brand tags are associated with product 2
        assertThat(
            brandProductTagManager.getAllBrandProductTags(
                brandToken = brand.token,
                page = 1,
                pageSize = 20,
                query = null,
                excludeProduct = product2.token!!.toToken(),
            ).results,
        ).isEmpty()
    }

    @Test
    fun `does not reuse a tag when the requested name only matches via LIKE wildcards`() {
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("updatedXtag"),
        )
        brandProductTagManager.createBrandProductTag(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            tagNames = listOf("updated_tag"),
        )

        assertThat(associatedTagNames(product.token!!.toToken()))
            .containsExactlyInAnyOrder("updatedXtag", "updated_tag")
    }

    private fun associatedTagNames(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND> = brand.token,
    ): List<String> {
        return brandProductTagManager.getAssociatedBrandProductTags(brandToken, productToken).map { it.name!! }
    }

    private fun withMaxTagsPerProduct(maxTagsPerProduct: Int, block: () -> Unit) {
        settingsMutator.writeSingleValue(
            MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT,
            maxTagsPerProduct,
        )
        try {
            block()
        } finally {
            settingsMutator.writeSingleValue(
                MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT,
                MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT.metadata.defaultValue,
            )
        }
    }
}
