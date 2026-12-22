package com.faire.catalogs.product_change_history

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.service.hasProductChangeHistoryLoggedEntityFieldAnnotation
import com.faire.catalogs.product_change_history.service.isProductChangeHistoryLoggedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DbEntity
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import javax.persistence.Embedded
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.javaField

/**
 * Test to validate the proper usage of @ProductChangeHistoryLoggedEntity and
 * @ProductChangeHistoryLoggedEntity.Field annotations.
 *
 * This test ensures:
 * 1. Fields annotated with @ProductChangeHistoryLoggedEntity.Field are only present in entities
 *    that are also annotated with @ProductChangeHistoryLoggedEntity. This prevents accidental
 *    mismatches where engineers add the field annotation without the required entity annotation,
 *    which would result in the field not being tracked.
 *
 * 2. All entities annotated with @ProductChangeHistoryLoggedEntity have at least one field
 *    annotated with @ProductChangeHistoryLoggedEntity.Field. This prevents accidentally adding
 *    the entity annotation without any tracked fields, which would be wasteful.
 */
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@MiskTest(startService = true)
internal class ProductChangeHistoryLoggedEntityAnnotationValidationTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(TestProductChangeHistoryEntitiesModule)
        }
    }

    @Inject
    private lateinit var dbEntities: Set<Class<out DbEntity>>

    @Test
    fun `fields annotated with ProductChangeHistoryLoggedEntity_Field must be in entities annotated with ProductChangeHistoryLoggedEntity`() {
        val violations = mutableListOf<AnnotationViolation>()

        val embeddableClassesOnLoggedEntities = getEmbeddableClassesOnLoggedEntities()

        for (entityClass in dbEntities) {
            // Check direct fields on the entity
            violations.addAll(findDirectFieldsAnnotatedWithoutEntityAnnotation(entityClass))

            // Check fields in embedded classes
            violations.addAll(findEmbeddedFieldsAnnotatedWithoutEntityAnnotation(entityClass, embeddableClassesOnLoggedEntities))
        }

        // Assert no violations found
        assertThat(violations)
            .withFailMessage {
                buildViolationMessage(violations)
            }
            .isEmpty()
    }

    @Test
    fun `entities annotated with ProductChangeHistoryLoggedEntity must have at least one field annotated with ProductChangeHistoryLoggedEntity_Field`() {
        val entitiesWithoutFields = mutableListOf<Class<out DbEntity>>()

        // Check all registered DbEntity classes, excluding test fixtures
        for (entityClass in dbEntities) {
            if (!entityClass.isProductChangeHistoryLoggedEntity()) continue

            if (!hasAtLeastOneAnnotatedField(entityClass)) {
                entitiesWithoutFields.add(entityClass)
            }
        }

        // Assert no violations found
        assertThat(entitiesWithoutFields)
            .withFailMessage {
                buildMissingFieldsMessage(entitiesWithoutFields)
            }
            .isEmpty()
    }

    private fun hasAtLeastOneAnnotatedField(entityClass: Class<out DbEntity>): Boolean {
        // Check direct fields on the entity
        for (property in entityClass.kotlin.memberProperties) {
            if (property.hasProductChangeHistoryLoggedEntityFieldAnnotation()) {
                return true
            }
        }

        // Check fields in embedded classes
        for (property in entityClass.kotlin.memberProperties) {
            if (property.javaField?.isAnnotationPresent(Embedded::class.java) == true) {
                val embeddedClass = property.javaField?.type ?: continue

                for (embeddedProperty in embeddedClass.kotlin.memberProperties) {
                    if (embeddedProperty.hasProductChangeHistoryLoggedEntityFieldAnnotation()) {
                        return true
                    }
                }
            }
        }

        return false
    }

    /**
     * Finds violations where fields on the entity itself have @ProductChangeHistoryLoggedEntity.Field
     * but the entity lacks @ProductChangeHistoryLoggedEntity.
     */
    private fun findDirectFieldsAnnotatedWithoutEntityAnnotation(entityClass: Class<out DbEntity>): List<AnnotationViolation> {
        val violations = mutableListOf<AnnotationViolation>()
        val hasEntityAnnotation = entityClass.isProductChangeHistoryLoggedEntity()

        for (property in entityClass.kotlin.memberProperties) {
            if (property.hasProductChangeHistoryLoggedEntityFieldAnnotation() && !hasEntityAnnotation) {
                violations.add(
                    AnnotationViolation(
                        entityClass = entityClass,
                        fieldName = property.name,
                        containingClass = entityClass,
                    ),
                )
            }
        }

        return violations
    }

    /**
     * Returns all embeddable classes used by at least one db entity with the
     * @ProductChangeHistoryLoggedEntity annotation.
     */
    private fun getEmbeddableClassesOnLoggedEntities(): Set<Class<*>> {
        val embeddableClassesOnLoggedEntities = mutableSetOf<Class<*>>()

        for (entityClass in dbEntities) {
            if (!entityClass.isProductChangeHistoryLoggedEntity()) continue

            for (property in entityClass.kotlin.memberProperties) {
                if (property.javaField?.isAnnotationPresent(Embedded::class.java) == true) {
                    val embeddedClass = property.javaField?.type ?: continue
                    embeddableClassesOnLoggedEntities.add(embeddedClass)
                }
            }
        }

        return embeddableClassesOnLoggedEntities
    }

    /**
     * Finds violations where fields in @Embeddable classes have @ProductChangeHistoryLoggedEntity.Field
     * but the embeddable class is NOT used by any entity with @ProductChangeHistoryLoggedEntity.
     */
    private fun findEmbeddedFieldsAnnotatedWithoutEntityAnnotation(
        entityClass: Class<out DbEntity>,
        embeddableClassValidation: Set<Class<*>>,
    ): List<AnnotationViolation> {
        val violations = mutableListOf<AnnotationViolation>()

        for (property in entityClass.kotlin.memberProperties) {
            if (property.javaField?.isAnnotationPresent(Embedded::class.java) == true) {
                val embeddedClass = property.javaField?.type ?: continue

                for (embeddedProperty in embeddedClass.kotlin.memberProperties) {
                    if (
                        embeddedProperty.hasProductChangeHistoryLoggedEntityFieldAnnotation()
                        && !embeddableClassValidation.contains(embeddedClass)
                    ) {
                        violations.add(
                            AnnotationViolation(
                                entityClass = entityClass,
                                fieldName = embeddedProperty.name,
                                containingClass = embeddedClass,
                            ),
                        )
                    }
                }
            }
        }

        return violations
    }

    private fun buildViolationMessage(violations: List<AnnotationViolation>): String {
        val message = StringBuilder()
        message.appendLine(
            "The following fields have @ProductChangeHistoryLoggedEntity.Field but their declaring entity " +
                "lacks @ProductChangeHistoryLoggedEntity:",
        )
        message.appendLine()

        for (violation in violations) {
            message.appendLine("- Entity: ${violation.entityClass.name}")
            message.appendLine("  Field: ${violation.fieldName} (in ${violation.containingClass.name})")
            message.appendLine()
        }

        message.appendLine(
            "Please add @ProductChangeHistoryLoggedEntity to the entity classes or remove the " +
                "@ProductChangeHistoryLoggedEntity.Field annotations.",
        )

        return message.toString()
    }

    private fun buildMissingFieldsMessage(entitiesWithoutFields: List<Class<out DbEntity>>): String {
        val message = StringBuilder()
        message.appendLine(
            "The following entities have @ProductChangeHistoryLoggedEntity but no fields annotated with " +
                "@ProductChangeHistoryLoggedEntity.Field:",
        )
        message.appendLine()

        for (entityClass in entitiesWithoutFields) {
            message.appendLine("- Entity: ${entityClass.name}")
        }
        message.appendLine()

        message.appendLine(
            "Please add @ProductChangeHistoryLoggedEntity.Field to at least one field in these entities, " +
                "or remove the @ProductChangeHistoryLoggedEntity annotation if tracking is not needed.",
        )

        return message.toString()
    }

    private data class AnnotationViolation(
        val entityClass: Class<out DbEntity>,
        val fieldName: String,
        val containingClass: Class<*>,
    )
}
