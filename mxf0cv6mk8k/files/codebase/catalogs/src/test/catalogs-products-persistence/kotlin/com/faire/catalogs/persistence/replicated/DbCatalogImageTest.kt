package com.faire.catalogs.persistence.replicated

import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)
internal class DbCatalogImageTest {

    @Test
    fun `addTag preserves collection identity when tag already present`() {
        val image = createImageWithTags("hero", "product")
        val tagsBefore = image.tags

        image.addTag("hero")

        assertThat(image.tags).isSameAs(tagsBefore)
    }

    @Test
    fun `addTag mutates collection when tag is new`() {
        val image = createImageWithTags("hero")
        val tagsBefore = image.tags

        image.addTag("product")

        assertThat(image.tags).isNotSameAs(tagsBefore)
        assertThat(image.tags).containsExactlyInAnyOrder("hero", "product")
    }

    @Test
    fun `removeTag preserves collection identity when tag not present`() {
        val image = createImageWithTags("hero")
        val tagsBefore = image.tags

        image.removeTag("absent")

        assertThat(image.tags).isSameAs(tagsBefore)
    }

    @Test
    fun `removeTag mutates collection when tag is present`() {
        val image = createImageWithTags("hero", "product")
        val tagsBefore = image.tags

        image.removeTag("product")

        assertThat(image.tags).isNotSameAs(tagsBefore)
        assertThat(image.tags).containsExactly("hero")
    }

    @Test
    fun `setImageTags preserves collection identity when tags are equal`() {
        val image = createImageWithTags("hero", "product")
        val tagsBefore = image.tags

        image.setImageTags(setOf("hero", "product"))

        assertThat(image.tags).isSameAs(tagsBefore)
    }

    @Test
    fun `setImageTags replaces collection when tags differ`() {
        val image = createImageWithTags("hero")
        val tagsBefore = image.tags

        image.setImageTags(setOf("hero", "product"))

        assertThat(image.tags).isNotSameAs(tagsBefore)
        assertThat(image.tags).containsExactlyInAnyOrder("hero", "product")
    }

    @Test
    fun `setType preserves collection identity when type unchanged`() {
        val image = createImageWithTags("hero")
        image.setType(Image.Type.HERO)
        val tagsBefore = image.tags
        val typeBefore = image.type

        image.setType(Image.Type.HERO)

        assertThat(image.type).isEqualTo(typeBefore)
        assertThat(image.tags).isSameAs(tagsBefore)
    }

    @Test
    fun `setType mutates tags when type changes`() {
        val image = createImageWithTags()
        image.setType(Image.Type.PRODUCT)
        val tagsBefore = image.tags

        image.setType(Image.Type.HERO)

        assertThat(image.type).isEqualTo(Image.Type.HERO)
        assertThat(image.tags).isNotSameAs(tagsBefore)
    }

    private fun createImageWithTags(vararg tags: String): DbCatalogImage {
        val image = DbCatalogImage()
        if (tags.isNotEmpty()) {
            image.setImageTags(tags.toSet())
        }
        return image
    }
}
