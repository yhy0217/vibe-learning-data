package com.faire.core.jobqueue

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Qualifier
import java.lang.annotation.Inherited

/**
 * Annotation to tag MqJobs that will not run in tests unless explicitly included in RunJobs::optInJobCategories
 *
 * Marked with [Inherited] so that subclasses of an annotated [MqJob] base class (e.g. layout
 * calculator job hierarchies) automatically inherit the opt-in requirement.
 **/
@TagProductArea(ProductArea.JOBS)
@Inherited
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@Qualifier
annotation class JobRequiresOptInForTest(val category: Category) {
    enum class Category {
        TRANSLATIONS,
        ANTI_ABUSE,
        BRAND_INDEXING,
        PRODUCT_INDEXING,
        STRIPE_BALANCE_TRANSACTIONS,
        LAYOUT,
        LQ_CONTENT_GENERATION,
        AUTO_REIMBURSEMENT,
    }
}
