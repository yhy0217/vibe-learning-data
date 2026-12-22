package com.faire.catalogs.products.metrics

import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels
import com.faire.proto.data.Product

/**
 * Shared bounded enum dimensions for product validation counters.
 */
internal interface ProductValidationLabelScope : MetricLabelScope {
    enum class Operation {
        CREATE,
        UPDATE,
    }

    enum class ValidationPhase {
        PRE_CREATE,
        PRE_UPDATE,
        POST_UPDATE,
    }

    enum class LifecycleState {
        DRAFT,
        PUBLISHED,
        UNPUBLISHED,
        SOFT_DELETED,
        UNSPECIFIED,
        ;

        companion object {
            fun from(state: Product.LifecycleState?): LifecycleState = when (state) {
                Product.LifecycleState.DRAFT -> DRAFT
                Product.LifecycleState.PUBLISHED -> PUBLISHED
                Product.LifecycleState.UNPUBLISHED -> UNPUBLISHED
                Product.LifecycleState.SOFT_DELETED -> SOFT_DELETED
                null -> UNSPECIFIED
            }
        }
    }

    object Labels : MetricLabels<ProductValidationLabelScope>() {
        val OPERATION = enumLabel<Operation>(
            name = "operation",
            description = "ProductManager write operation being validated.",
        )
        val VALIDATION_PHASE = enumLabel<ValidationPhase>(
            name = "validation_phase",
            description = "Validation pass within ProductManager.",
        )
        val LIFECYCLE_STATE = enumLabel<LifecycleState>(
            name = "lifecycle_state",
            description = """
                Lifecycle state of the product being validated; UNSPECIFIED on PRE_UPDATE when omitted from a partial update request.
            """.trimIndent(),
        )
        val CREATED_WITH = enumLabel<Product.CreatedWith>(
            name = "created_with",
            description = """
                Source of the product write request (e.g. brand portal, Shopify, external API); CREATED_WITH_UNKNOWN when unset.
            """.trimIndent(),
        )
    }
}
