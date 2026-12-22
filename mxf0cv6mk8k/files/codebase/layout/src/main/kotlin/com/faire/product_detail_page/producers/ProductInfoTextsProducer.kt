package com.faire.product_detail_page.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.ProductExclusivityMessage
import com.faire.product_detail_page.producers.qualifiers.ProductFirstOrderBenefitPromoMessage
import com.faire.product_detail_page.producers.qualifiers.ProductFreeReturnsMessage
import com.faire.product_detail_page.producers.qualifiers.ProductRestrictionMessages
import com.faire.product_detail_page.producers.qualifiers.ProductShippingMessages
import com.faire.proto.data.InformationMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Assembles the PDP's info texts. Pure composition: the only decision it makes of its own is the mobile check.
 *
 * **The list order is the rendered order** on the page, fixed by `listOfNotNull` plus the trailing concatenation.
 * A reordering is a silent visual change that no type will catch, so it is a literal port of the monolith's
 * `ProductInfoTextsProducer` rather than a re-derivation.
 *
 * Only the exclusivity message is suppressed on mobile — the free-returns message is not, despite the symmetry
 * suggesting it should be. That matches the monolith, where the header-tag badge stopped carrying free returns.
 *
 * `shipsFromInfo.message` is non-null here and nullable there, so the first element is always present. That is not
 * a behavioural difference: every branch of the monolith's `generateForProductPage` returns a message or throws, so
 * the nullable type never carried a null on this path. `listOfNotNull` is kept anyway, so the two bodies stay
 * diffable.
 */
@Singleton
internal class ProductInfoTextsProducer @Inject constructor(
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : Producer {
    @Produces
    fun produces(
        shipsFromInfo: ProductPageShipsFromInfo,
        @ProductFirstOrderBenefitPromoMessage productFirstOrderBenefitPromoMessage: InformationMessage?,
        @ProductFreeReturnsMessage productFreeReturnsMessage: InformationMessage?,
        @ProductRestrictionMessages productRestrictionMessages: InformationMessage?,
        @ProductExclusivityMessage productExclusivityMessage: InformationMessage?,
        @ProductShippingMessages productShippingMessages: Result<List<InformationMessage>>,
    ): List<InformationMessage> {
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true

        return listOfNotNull(
            shipsFromInfo.message,
            productFirstOrderBenefitPromoMessage,
            productRestrictionMessages,
            productFreeReturnsMessage,
            productExclusivityMessage.takeUnless { isMobileApp },
        ) + productShippingMessages.getOrElse { listOf() }
    }
}
