package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.service.ProductCustomizationContentHasher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductCustomizationContentHasherTest {
    @Test
    fun `hash includes v6 prefix`() {
        val hash = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Color",
            instructions = "Choose a color",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        assertThat(hash).startsWith("v6:")
    }

    @Test
    fun `identical inputs produce identical hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.IMAGE,
            fieldName = "Design",
            instructions = "Upload your design",
            acceptedFileTypes = listOf("pdf", "jpg"),
            activeAllowedValues = listOf("token1" to "Label 1", "token2" to "Label 2"),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.IMAGE,
            fieldName = "Design",
            instructions = "Upload your design",
            acceptedFileTypes = listOf("pdf", "jpg"),
            activeAllowedValues = listOf("token1" to "Label 1", "token2" to "Label 2"),
        )

        assertThat(hash2).isEqualTo(hash1)
    }

    @Test
    fun `different order of allowed values produces same hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Pick size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_a" to "Small", "token_b" to "Large"),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Pick size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_b" to "Large", "token_a" to "Small"),
        )

        assertThat(hash2).isEqualTo(hash1)
    }

    @Test
    fun `different order of accepted file types produces same hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.IMAGE,
            fieldName = "Files",
            instructions = "Upload files",
            acceptedFileTypes = listOf("pdf", "jpg", "png"),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.IMAGE,
            fieldName = "Files",
            instructions = "Upload files",
            acceptedFileTypes = listOf("png", "pdf", "jpg"),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isEqualTo(hash1)
    }

    @Test
    fun `changed accepted file types produces different hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.IMAGE,
            fieldName = "Files",
            instructions = "Upload files",
            acceptedFileTypes = listOf("pdf", "jpg"),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.IMAGE,
            fieldName = "Files",
            instructions = "Upload files",
            acceptedFileTypes = listOf("pdf", "png"),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `changed fieldName produces different hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Color",
            instructions = "Choose",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Colour",
            instructions = "Choose",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `changed instructions produces different hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Color",
            instructions = "Pick a color",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Color",
            instructions = "Choose a color",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `changed type produces different hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Field",
            instructions = "Instructions",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.IMAGE,
            fieldName = "Field",
            instructions = "Instructions",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `renamed allowed value produces different hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Choose size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_a" to "Small"),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Choose size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_a" to "Petite"),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `added allowed value produces different hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Choose size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_a" to "Small"),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Choose size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_a" to "Small", "token_b" to "Large"),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `removed allowed value produces different hash`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Choose size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_a" to "Small", "token_b" to "Large"),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.LIST,
            fieldName = "Size",
            instructions = "Choose size",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf("token_a" to "Small"),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `collision test - would collide with naive string concatenation`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "a|b",
            instructions = "c",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "a",
            instructions = "b|c",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isNotEqualTo(hash1)
    }

    @Test
    fun `null fieldName is treated as empty string`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = null,
            instructions = "Instructions",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "",
            instructions = "Instructions",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isEqualTo(hash1)
    }

    @Test
    fun `null instructions is treated as empty string`() {
        val hash1 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Field",
            instructions = null,
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        val hash2 = ProductCustomizationContentHasher.hash(
            type = CustomizationType.TEXT,
            fieldName = "Field",
            instructions = "",
            acceptedFileTypes = listOf(),
            activeAllowedValues = listOf(),
        )

        assertThat(hash2).isEqualTo(hash1)
    }
}
