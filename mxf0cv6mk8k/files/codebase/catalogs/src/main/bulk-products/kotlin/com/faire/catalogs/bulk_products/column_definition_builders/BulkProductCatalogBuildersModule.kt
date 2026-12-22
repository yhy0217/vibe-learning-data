package com.faire.catalogs.bulk_products.column_definition_builders

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CLEAN_PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_DUTCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ITALIAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_PORTUGUESE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_SPANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_SWEDISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_DUTCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ITALIAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_PORTUGUESE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_SPANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_SWEDISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARGET_CUSTOMER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingAttributeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingCaseSizeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingCleanProductTypeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingMeasurementUnitColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingMeasurementValueColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingMinOrderQuantityColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingProductDescriptionColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingProductDescriptionLanguagesColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingProductNameColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingProductNameLanguagesColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingProductTypeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingSellingMethodColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingTargetCustomerColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.AttributeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.CleanProductTypeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.CustomLeadTimeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.CustomizationGroupColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationCaseSizeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationMeasurementUnitColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationMeasurementValueColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationMinOrderQuantityColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationSellingMethodColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.ProductStatusV2ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.ProductTypeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.TargetCustomerColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.service.ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.service.OnboardingColumns
import com.faire.catalogs.bulk_products.column_definition_builders.service.PostActivationColumns
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.TaxonomyAttributeColumns
import com.faire.core.misk.inject.KAbstractModule

internal object BulkProductCatalogBuildersModule : KAbstractModule() {
    override fun configure() {
        newAnnotatedMapBinder<
            ProductColumnIdentifier,
            ColumnDefinitionBuilder<ProductOrOptionData>,
            PostActivationColumns,
            >().apply {
            addBinding(STATUS_V2).to<ProductStatusV2ColumnDefinitionBuilder>()
            addBinding(PRODUCT_TYPE).to<ProductTypeColumnDefinitionBuilder>()
            addBinding(CLEAN_PRODUCT_TYPE).to<CleanProductTypeColumnDefinitionBuilder>()
            addBinding(TARGET_CUSTOMER).to<TargetCustomerColumnDefinitionBuilder>()

            TaxonomyAttributeColumns.IDENTIFIERS.forEach { attribute ->
                addBinding(attribute).to<AttributeColumnDefinitionBuilder>()
            }

            addBinding(ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY)
                .to<PostActivationMinOrderQuantityColumnDefinitionBuilder>()
            addBinding(CASE_QUANTITY).to<PostActivationCaseSizeColumnDefinitionBuilder>()
            addBinding(SELLING_METHOD).to<PostActivationSellingMethodColumnDefinitionBuilder>()
            addBinding(MIN_ORDER_QUANTITY_TYPE).to<PostActivationSellingMethodColumnDefinitionBuilder>()

            listOf(
                WEIGHT,
                LENGTH,
                WIDTH,
                HEIGHT,
                ITEM_WEIGHT,
                ITEM_LENGTH,
                ITEM_WIDTH,
                ITEM_HEIGHT,
                CASE_WEIGHT,
                CASE_LENGTH,
                CASE_WIDTH,
                CASE_HEIGHT,
                CASE_PACKAGE_WEIGHT,
                CASE_PACKAGE_LENGTH,
                CASE_PACKAGE_WIDTH,
                CASE_PACKAGE_HEIGHT,
                PACKAGED_WEIGHT,
                PACKAGED_LENGTH,
                PACKAGED_WIDTH,
                PACKAGED_HEIGHT,
            ).forEach { attribute ->
                addBinding(attribute).to<PostActivationMeasurementValueColumnDefinitionBuilder>()
            }

            listOf(
                ITEM_WEIGHT_UNIT,
                ITEM_DIMENSIONS_UNIT,
                CASE_WEIGHT_UNIT,
                CASE_DIMENSIONS_UNIT,
                CASE_PACKAGE_WEIGHT_UNIT,
                CASE_PACKAGE_DIMENSIONS_UNIT,
                PACKAGED_WEIGHT_UNIT,
                PACKAGED_DIMENSIONS_UNIT,
            ).forEach { itemUnit ->
                addBinding(itemUnit).to<PostActivationMeasurementUnitColumnDefinitionBuilder>()
            }

            addBinding(CUSTOM_LEAD_TIME).to<CustomLeadTimeColumnDefinitionBuilder>()
            CustomizationGroupColumns.identifiers.forEach { customizationGroupColumn ->
                addBinding(customizationGroupColumn).to<CustomizationGroupColumnDefinitionBuilder>()
            }
        }

        newAnnotatedMapBinder<
            ProductColumnIdentifier,
            ColumnDefinitionBuilder<ProductOrOptionData>,
            OnboardingColumns,
            >().apply {
            addBinding(PRODUCT_NAME).to<OnboardingProductNameColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION).to<OnboardingProductDescriptionColumnDefinitionBuilder>()

            addBinding(PRODUCT_NAME_ENGLISH).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_FRENCH).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_GERMAN).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_ITALIAN).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_SPANISH).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_DUTCH).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_PORTUGUESE).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_SWEDISH).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_DANISH).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_NAME_POLISH).to<OnboardingProductNameLanguagesColumnDefinitionBuilder>()

            addBinding(PRODUCT_DESCRIPTION_ENGLISH).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_FRENCH).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_GERMAN).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_ITALIAN).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_SPANISH).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_DUTCH).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_PORTUGUESE).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_SWEDISH).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_DANISH).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()
            addBinding(PRODUCT_DESCRIPTION_POLISH).to<OnboardingProductDescriptionLanguagesColumnDefinitionBuilder>()

            listOf(
                CARE_INSTRUCTIONS,
                SEASON,
                PRIMARY_AESTHETIC,
                PRIMARY_OCCASION,
                PRIMARY_FIT,
                SECONDARY_AESTHETIC,
                SECONDARY_OCCASION,
                SECONDARY_FIT,
            ).forEach { attribute ->
                addBinding(attribute).to<OnboardingAttributeColumnDefinitionBuilder>()
            }

            addBinding(PRODUCT_TYPE).to<OnboardingProductTypeColumnDefinitionBuilder>()
            addBinding(CLEAN_PRODUCT_TYPE).to<OnboardingCleanProductTypeColumnDefinitionBuilder>()
            addBinding(TARGET_CUSTOMER).to<OnboardingTargetCustomerColumnDefinitionBuilder>()
            addBinding(ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY)
                .to<OnboardingMinOrderQuantityColumnDefinitionBuilder>()
            addBinding(CASE_QUANTITY).to<OnboardingCaseSizeColumnDefinitionBuilder>()
            addBinding(SELLING_METHOD).to<OnboardingSellingMethodColumnDefinitionBuilder>()
            addBinding(MIN_ORDER_QUANTITY_TYPE).to<OnboardingSellingMethodColumnDefinitionBuilder>()

            listOf(
                ITEM_WEIGHT,
                ITEM_LENGTH,
                ITEM_WIDTH,
                ITEM_HEIGHT,
                CASE_WEIGHT,
                CASE_LENGTH,
                CASE_WIDTH,
                CASE_HEIGHT,
                CASE_PACKAGE_WEIGHT,
                CASE_PACKAGE_LENGTH,
                CASE_PACKAGE_WIDTH,
                CASE_PACKAGE_HEIGHT,
                PACKAGED_WEIGHT,
                PACKAGED_LENGTH,
                PACKAGED_WIDTH,
                PACKAGED_HEIGHT,
            ).forEach { attribute ->
                addBinding(attribute).to<OnboardingMeasurementValueColumnDefinitionBuilder>()
            }

            listOf(
                ITEM_WEIGHT_UNIT,
                ITEM_DIMENSIONS_UNIT,
                CASE_WEIGHT_UNIT,
                CASE_DIMENSIONS_UNIT,
                CASE_PACKAGE_WEIGHT_UNIT,
                CASE_PACKAGE_DIMENSIONS_UNIT,
                PACKAGED_WEIGHT_UNIT,
                PACKAGED_DIMENSIONS_UNIT,
            ).forEach { itemUnit ->
                addBinding(itemUnit).to<OnboardingMeasurementUnitColumnDefinitionBuilder>()
            }
        }
    }
}
