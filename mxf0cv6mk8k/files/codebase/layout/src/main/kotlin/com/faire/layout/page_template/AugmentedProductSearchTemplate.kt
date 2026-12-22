package com.faire.layout.page_template

import com.faire.layout.page_template.PageTemplates.PageTemplate

/**
 * Represents different types of augmented product search templates.
 * Each subclass corresponds to a specific template type with its own properties that are determined at runtime.
 * NOTE: Should only be used when the template cannot be known at compile time on the Layout service.
 */
internal sealed interface AugmentedProductSearchTemplate {
    val template: PageTemplate<*>

    /**
     * Template for a carousel with an irrelevant row.
     * Both the irrelevant row index and carousel are return from Search service.
     */
    class IrrelevantCarouselTemplate(
        override val template: PageTemplate<*>,
        val irrelevantRowIndex: Int,
    ) : AugmentedProductSearchTemplate

    /**
     * Template without an injected irrelevance carousel.
     */
    class UnmodifiedTemplate(
        override val template: PageTemplate<*>,
    ) : AugmentedProductSearchTemplate
}
