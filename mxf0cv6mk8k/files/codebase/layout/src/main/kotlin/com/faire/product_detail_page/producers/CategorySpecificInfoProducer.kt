package com.faire.product_detail_page.producers

import com.faire.pdp.producers.CategoryInformationSectionDecorator
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.DescriptionInfoSection
import com.faire.product_detail_page.producers.qualifiers.DetailsInfoSection
import com.faire.product_detail_page.producers.qualifiers.DimensionsAndWeightInfoSection
import com.faire.product_detail_page.producers.qualifiers.EcoFriendlyInfoSection
import com.faire.product_detail_page.producers.qualifiers.IngredientsInfoSection
import com.faire.product_detail_page.producers.qualifiers.MaterialsInfoSection
import com.faire.product_detail_page.producers.qualifiers.SafetyInfoSection
import com.faire.product_detail_page.producers.qualifiers.ShelfLifeAndStorageInfoSection
import com.faire.proto.data.CategorizedInformation
import com.faire.proto.data.CategoryInformationSection
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * All eight section producers emit the same `CategoryInformationSection?` type, so the graph can only tell them
 * apart by qualifier. The [Dependency] annotations below are what bind each producer to its qualifier; the
 * section producers themselves declare an unqualified return type and are unaware of this aggregation.
 */
@Singleton
@RunOnRequestThread
@Dependency(DescriptionInfoSectionProducer::class, DescriptionInfoSection::class)
@Dependency(MaterialsInfoSectionProducer::class, MaterialsInfoSection::class)
@Dependency(IngredientsInfoSectionProducer::class, IngredientsInfoSection::class)
@Dependency(DimensionsAndWeightInfoSectionProducer::class, DimensionsAndWeightInfoSection::class)
@Dependency(ShelfLifeAndStorageInfoSectionProducer::class, ShelfLifeAndStorageInfoSection::class)
@Dependency(SafetyInfoSectionProducer::class, SafetyInfoSection::class)
@Dependency(DetailsInfoSectionProducer::class, DetailsInfoSection::class)
@Dependency(EcoFriendlyInfoSectionProducer::class, EcoFriendlyInfoSection::class)
internal class CategorySpecificInfoProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @DescriptionInfoSection descriptionSection: CategoryInformationSection?,
        @MaterialsInfoSection materialsSection: CategoryInformationSection?,
        @IngredientsInfoSection ingredientsSection: CategoryInformationSection?,
        @DimensionsAndWeightInfoSection dimensionsAndWeightSection: CategoryInformationSection?,
        @ShelfLifeAndStorageInfoSection shelfLifeAndStorageSection: CategoryInformationSection?,
        @SafetyInfoSection safetySection: CategoryInformationSection?,
        @DetailsInfoSection detailsSection: CategoryInformationSection?,
        @EcoFriendlyInfoSection ecoFriendlySection: CategoryInformationSection?,
    ): CategorizedInformation? {
        // Decorate every section with its stable, locale-independent type from the single-source-of-truth
        // catalog. Doing it here (rather than in each section producer) guarantees no section reaches the
        // response or analytics without a type set.
        val sections = CategoryInformationSectionDecorator.decorate(
            descriptionSection = descriptionSection,
            materialsSection = materialsSection,
            ingredientsSection = ingredientsSection,
            dimensionsAndWeightSection = dimensionsAndWeightSection,
            shelfLifeAndStorageSection = shelfLifeAndStorageSection,
            safetySection = safetySection,
            detailsSection = detailsSection,
            ecoFriendlySection = ecoFriendlySection,
        )

        if (sections.isEmpty()) return null

        return CategorizedInformation(sections = sections)
    }
}
