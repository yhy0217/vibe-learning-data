package com.faire.pdp.producers

import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.PdpCategoryInformationSectionType
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DIMENSIONS_AND_WEIGHT
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_ECO_FRIENDLY
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_MATERIALS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_SAFETY_INFORMATION
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_SHELF_LIFE_AND_STORAGE

/**
 * Single source of truth for the curated PDP "category specific info" section catalog.
 *
 * Each curated section is paired here with its stable, locale-independent
 * [PdpCategoryInformationSectionType]. Stamping the type in this one place (rather than inside each
 * individual section producer) makes it structurally impossible to emit a section into the response
 * without a type: every section that flows into the response is run through [decorate], and the
 * catalog entry that carries it cannot exist without a corresponding enum value.
 *
 * `CategoryInformationSectionDecoratorTest` enforces that every non-[unknown][unknownType] enum value is
 * either mapped here exactly once or listed in [pdpSectionsOnlyTypes], so adding a new enum value forces
 * an explicit decision (and adding a new section forces a new enum value), keeping the catalog and the
 * enum in sync along with telemetry coverage.
 */
object CategoryInformationSectionDecorator {
    /**
     * The default/drift-signal type. Any section that cannot be mapped to a curated type intentionally
     * falls through to this value.
     */
    val unknownType: PdpCategoryInformationSectionType =
        PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN

    /**
     * Types emitted only by the PDP sections content suggestion, never by the curated catalog.
     * If the XP passes, we will integrate these in with the rest of the sections.
     */
    val pdpSectionsOnlyTypes: Set<PdpCategoryInformationSectionType> = setOf(
        PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_MATERIALS_AND_CARE,
        PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_MATERIALS_AND_FINISH,
        PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS_AND_FORMULATION,
        PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS_AND_ALLERGENS,
        PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_STORAGE_AND_PACKAGING,
        PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_STYLE_AND_FIT,
    )

    /**
     * Decorates each present section with its catalog type, dropping the absent ones. The returned list
     * is in curated display order. Keyed off [PdpCategoryInformationSectionType] so a section can never
     * be added to the output without an explicit type.
     */
    fun decorate(
        descriptionSection: CategoryInformationSection?,
        materialsSection: CategoryInformationSection?,
        ingredientsSection: CategoryInformationSection?,
        dimensionsAndWeightSection: CategoryInformationSection?,
        shelfLifeAndStorageSection: CategoryInformationSection?,
        safetySection: CategoryInformationSection?,
        detailsSection: CategoryInformationSection?,
        ecoFriendlySection: CategoryInformationSection?,
    ): List<CategoryInformationSection> = listOf(
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION to descriptionSection,
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_MATERIALS to materialsSection,
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS to ingredientsSection,
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_DIMENSIONS_AND_WEIGHT to dimensionsAndWeightSection,
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_SHELF_LIFE_AND_STORAGE to shelfLifeAndStorageSection,
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_SAFETY_INFORMATION to safetySection,
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS to detailsSection,
        PDP_CATEGORY_INFORMATION_SECTION_TYPE_ECO_FRIENDLY to ecoFriendlySection,
    ).mapNotNull { (type, section) -> section?.copy(type = type) }
}
