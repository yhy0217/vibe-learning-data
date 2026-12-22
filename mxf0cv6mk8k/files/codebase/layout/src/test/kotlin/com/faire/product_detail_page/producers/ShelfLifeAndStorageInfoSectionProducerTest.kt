package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.FoodAndBeverageAttributeSlugs
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ShelfLifeAndStorageInfoSectionProducerTest {

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()

    private val producer = ShelfLifeAndStorageInfoSectionProducer(
        settings = settings,
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
    }

    @Test
    fun `builds shelf life and storage tag lists in spec order`() {
        val section = producer.produces(
            listOf(
                tagged(FoodAndBeverageAttributeSlugs.STORAGE.id, "Refrigerate"),
                tagged(FoodAndBeverageAttributeSlugs.SHELF_LIFE.id, "12 months"),
            ),
        )

        val tagLists = section!!.subsections.mapNotNull { it.tagList }
        assertThat(tagLists.map { it.title?.segments?.single()?.content }).containsExactly(
            "pdp.shelf_life_and_storage.shelf_life_subsection_title",
            "pdp.shelf_life_and_storage.storage_subsection_title",
        )
    }

    @Test
    fun `omits a subsection whose attribute has no values`() {
        val section = producer.produces(
            listOf(tagged(FoodAndBeverageAttributeSlugs.SHELF_LIFE.id, "12 months")),
        )

        assertThat(section!!.subsections).hasSize(1)
    }

    @Test
    fun `returns null when no shelf life or storage attributes are present`() {
        assertThat(producer.produces(listOf(tagged("ta-unrelated", "Nope")))).isNull()
    }

    private fun tagged(slug: String, vararg values: String): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = slug),
            values = values.map { ProductTaxonomyAttributeValue(value_ = it) },
        )
    }
}
