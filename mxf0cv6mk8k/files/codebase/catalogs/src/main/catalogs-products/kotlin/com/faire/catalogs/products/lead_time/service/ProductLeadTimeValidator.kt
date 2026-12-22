package com.faire.catalogs.products.lead_time.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.metrics.BrandProductLeadTimeUpdateMetric
import com.faire.catalogs.products.metrics.BrandProductLeadTimeUpdateMetric.Result
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS
import com.faire.product.exceptions.ProductValidationException.Type.LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@Singleton
@OpenForTesting
internal class ProductLeadTimeValidator @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) {
    fun validate(
        session: ReadSession,
        leadTimeConfig: ProductLeadTimeConfig?,
        dbProduct: DbCatalogProduct,
    ) {
        if (!isUpsertingLeadTimeConfig(leadTimeConfig)) {
            recordMetric(hasActiveCustomizations = false, result = Result.PASSED_VALIDATION)
            return
        }

        val hasActiveCustomizations = dbProduct.getActiveCustomizations().isNotEmpty()
        val hasInvalidBounds = hasInvalidLeadTimeBounds(leadTimeConfig)

        if (hasInvalidBounds) {
            recordMetric(hasActiveCustomizations = hasActiveCustomizations, result = Result.REJECTED_INVALID_BOUNDS)
            throw leadTimeConfigValidationException(LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND)
        }

        if (!hasActiveCustomizations) {
            recordMetric(hasActiveCustomizations = false, result = Result.REJECTED_NO_ACTIVE_CUSTOMIZATIONS)
            throw leadTimeConfigValidationException(CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS)
        }

        recordMetric(hasActiveCustomizations = hasActiveCustomizations, result = Result.PASSED_VALIDATION)
    }

    private fun recordMetric(hasActiveCustomizations: Boolean, result: Result) {
        BrandProductLeadTimeUpdateMetric.increment(
            BrandProductLeadTimeUpdateMetric.Labels.HAS_ACTIVE_CUSTOMIZATIONS withValue hasActiveCustomizations,
            BrandProductLeadTimeUpdateMetric.Labels.RESULT withValue result,
        )
    }

    private fun isUpsertingLeadTimeConfig(leadTimeConfig: ProductLeadTimeConfig?): Boolean {
        return leadTimeConfig != null &&
            (leadTimeConfig.lowerBoundLeadTimeDays != null || leadTimeConfig.upperBoundLeadTimeDays != null)
    }

    private fun hasInvalidLeadTimeBounds(leadTimeConfig: ProductLeadTimeConfig?): Boolean {
        val lowerBoundLeadTimeDays = leadTimeConfig?.lowerBoundLeadTimeDays
        val upperBoundLeadTimeDays = leadTimeConfig?.upperBoundLeadTimeDays
        return lowerBoundLeadTimeDays != null &&
            upperBoundLeadTimeDays != null &&
            lowerBoundLeadTimeDays > upperBoundLeadTimeDays
    }

    private fun leadTimeConfigValidationException(
        type: ProductValidationException.Type,
    ): ProductValidationException {
        return ProductValidationException(
            fieldName = "leadTimeConfig",
            type = type,
            localizedMessage = type.localizedMessage(),
            debugMessage = stringTranslator.get(
                LocaleKey.ENGLISH,
                type.localizationKey,
            ),
        )
    }
}
