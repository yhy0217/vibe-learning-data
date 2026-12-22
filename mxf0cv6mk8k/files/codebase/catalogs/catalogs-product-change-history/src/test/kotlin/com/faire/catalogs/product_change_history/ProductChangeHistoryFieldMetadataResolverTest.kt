package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryFieldMetadataResolver.getFieldMetadata
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryFieldMetadataResolver.getFieldType
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryFieldMetadataResolver.hasProductChangeHistoryLoggedFieldAnnotation
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryFieldMetadataResolver.isProductChangeHistoryLoggedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Transient

@ProductChangeHistoryLoggedEntity
private class TestLoggedEntity {
    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = LIFECYCLE_STATE)
    var trackedField: String? = null

    @Column
    var untrackedField: String? = null

    @Transient
    @ProductChangeHistoryLoggedEntity.Field(fieldType = WHOLESALE_PRICE)
    var annotatedTransientField: String? = null

    @Embedded
    var embedded: TestEmbeddedData? = null
}

private class TestUnloggedEntity {
    var someField: String? = null
}

private class TestEmbeddedData {
    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = WHOLESALE_PRICE)
    var trackedEmbeddedField: String? = null

    @Column
    var untrackedEmbeddedField: String? = null

    @Transient
    @ProductChangeHistoryLoggedEntity.Field(fieldType = LIFECYCLE_STATE)
    var annotatedButNotColumnField: String? = null
}

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryFieldMetadataResolverTest {

    @Test
    fun `isProductChangeHistoryLoggedEntity returns true for a class carrying the annotation`() {
        assertThat(isProductChangeHistoryLoggedEntity(TestLoggedEntity::class.java)).isTrue()
    }

    @Test
    fun `isProductChangeHistoryLoggedEntity returns false for a class without the annotation`() {
        assertThat(isProductChangeHistoryLoggedEntity(TestUnloggedEntity::class.java)).isFalse()
    }

    @Test
    fun `hasProductChangeHistoryLoggedFieldAnnotation returns true for a directly annotated field`() {
        assertThat(hasProductChangeHistoryLoggedFieldAnnotation(TestLoggedEntity::class.java, "trackedField")).isTrue()
    }

    @Test
    fun `hasProductChangeHistoryLoggedFieldAnnotation returns false for a field without the annotation`() {
        assertThat(hasProductChangeHistoryLoggedFieldAnnotation(TestLoggedEntity::class.java, "untrackedField")).isFalse()
    }

    @Test
    fun `hasProductChangeHistoryLoggedFieldAnnotation returns true for an embedded property with annotated nested fields`() {
        assertThat(hasProductChangeHistoryLoggedFieldAnnotation(TestLoggedEntity::class.java, "embedded")).isTrue()
    }

    @Test
    fun `getFieldType returns the field type declared on the annotation`() {
        assertThat(getFieldType(TestLoggedEntity::class.java, "trackedField")).isEqualTo(LIFECYCLE_STATE)
    }

    @Test
    fun `getFieldMetadata reports fields annotated outside a Column as directly annotated`() {
        // Hibernate's own propertyNames list excludes @Transient fields before this metadata is
        // consulted, so the resolver itself does not need to check @Column for direct fields.
        val metadata = getFieldMetadata(TestLoggedEntity::class.java, "annotatedTransientField")

        assertThat(metadata.isDirectlyAnnotated).isTrue()
    }

    @Test
    fun `getFieldMetadata finds annotated fields nested inside an embedded class`() {
        val metadata = getFieldMetadata(TestLoggedEntity::class.java, "embedded")

        assertThat(metadata.annotatedEmbeddedFields.map { it.nestedPropertyName }).containsExactly("trackedEmbeddedField")
    }

    @Test
    fun `getFieldMetadata excludes embedded fields without a Column annotation`() {
        val metadata = getFieldMetadata(TestLoggedEntity::class.java, "embedded")

        assertThat(metadata.annotatedEmbeddedFields.map { it.nestedPropertyName }).doesNotContain("annotatedButNotColumnField")
    }

    @Test
    fun `getFieldMetadata excludes embedded fields without the logged-field annotation`() {
        val metadata = getFieldMetadata(TestLoggedEntity::class.java, "embedded")

        assertThat(metadata.annotatedEmbeddedFields.map { it.nestedPropertyName }).doesNotContain("untrackedEmbeddedField")
    }

    @Test
    fun `getFieldMetadata returns no embedded fields for a non-embedded property`() {
        val metadata = getFieldMetadata(TestLoggedEntity::class.java, "trackedField")

        assertThat(metadata.annotatedEmbeddedFields).isEmpty()
    }

    @Test
    fun `getFieldMetadata exposes a property getter that reads the nested field value`() {
        val metadata = getFieldMetadata(TestLoggedEntity::class.java, "embedded")
        val embeddedField = metadata.annotatedEmbeddedFields.single { it.nestedPropertyName == "trackedEmbeddedField" }
        val embeddedData = TestEmbeddedData().apply { trackedEmbeddedField = "a value" }

        assertThat(embeddedField.propertyGetter.get(embeddedData)).isEqualTo("a value")
    }
}
