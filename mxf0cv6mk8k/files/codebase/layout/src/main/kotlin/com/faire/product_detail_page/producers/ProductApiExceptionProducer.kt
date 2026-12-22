package com.faire.product_detail_page.producers

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.ApiException.Companion.notFound
import com.faire.core.session.SessionData
import com.faire.layout.product.isPreorderOnly
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.HidePreorderableProduct
import com.faire.proto.data.Brand
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOrderabilityCounts
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Decides whether the product page is servable at all, returning the [ApiException] to surface if not.
 *
 * Reads [BaseProductProducer.BaseProductData] rather than the graph's `Product`, which is
 * [EnhancedProductProducer]'s output: enhancement filters inactive and preorder options and can itself throw
 * `notFound` on an empty option list, so gating on it would let that throw pre-empt the checks here.
 *
 * `productOrderabilityCounts` MUST come from [BaseProductProducer.BaseProductData] for the same reason its
 * KDoc gives — it has no [com.faire.proto.data.LayoutProduct] counterpart, so it is null on a converted
 * product. The preorder check below distinguishes `0L` from absent, so a null would return `forbidden` for
 * every product with no counts row.
 */
@Singleton
@RunOnRequestThread
internal class ProductApiExceptionProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        baseProductData: BaseProductProducer.BaseProductData,
        @HidePreorderableProduct shouldHidePreorderableProduct: Boolean,
        brand: Brand,
    ): ApiException? {
        val ineligibleLifecycleStateException = maybeGetIneligibleLifecycleStateException(
            sessionData = sessionData,
            lifecycleState = baseProductData.product.lifecycleState ?: LifecycleState.SOFT_DELETED,
        )
        if (ineligibleLifecycleStateException != null) return ineligibleLifecycleStateException

        val forbiddenPreorderProductException = maybeGetForbiddenPreorderProductException(
            shouldHidePreorderableProduct = shouldHidePreorderableProduct,
            productOrderabilityCounts = baseProductData.productOrderabilityCounts,
            brandName = brand.name ?: "",
        )
        if (forbiddenPreorderProductException != null) return forbiddenPreorderProductException

        return null
    }

    private fun maybeGetIneligibleLifecycleStateException(
        sessionData: SessionData,
        lifecycleState: LifecycleState,
    ): ApiException? {
        val eligibleLifecycleStates = if (sessionData.isBrand || sessionData.isFaireWorker) {
            setOf(LifecycleState.DRAFT, LifecycleState.PUBLISHED, LifecycleState.UNPUBLISHED)
        } else {
            setOf(LifecycleState.PUBLISHED)
        }

        return if (lifecycleState !in eligibleLifecycleStates) notFound() else null
    }

    private fun maybeGetForbiddenPreorderProductException(
        shouldHidePreorderableProduct: Boolean,
        productOrderabilityCounts: ProductOrderabilityCounts?,
        brandName: String,
    ): ApiException? {
        if (!shouldHidePreorderableProduct || !productOrderabilityCounts.isPreorderOnly()) return null

        return forbidden(
            "It looks like you don't have access to view this product. Please contact $brandName and request to be" +
                " added to their CRM. You will then be able to view $brandName's preorderable products.",
        )
    }
}
