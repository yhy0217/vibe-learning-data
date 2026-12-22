package com.faire.catalogs.products.validation

import com.faire.catalogs.brand.safety.service.InternalProductReviewFetcher
import com.faire.catalogs.products.validation.service.ProductProhibitedValidator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SAFETY)
internal class ProductProhibitedValidatorTest {
    private val internalProductReviewFetcher = FakeInternalProductReviewFetcher()
    private val validator =
        ProductProhibitedValidator(NoopStringTranslator(), internalProductReviewFetcher).testProxy()

    @Test
    fun `validate should not add error when product has no unpublished and hidden product review`() {
        val productToken = "p_01".toToken<PRODUCT>()
        internalProductReviewFetcher.addProductReview(productToken, isProhibited = false)

        val productUpdate =
            BrandProductUpdate(token = productToken.id, lifecycleState = Product.LifecycleState.PUBLISHED)
        assertThat(validator.validate(productUpdate, FieldMaskTree.Companion.allFields())).isEmpty()
    }

    @Test
    fun `validate should add error when product has unpublished and hidden product review`() {
        val productToken = "p_01".toToken<PRODUCT>()
        internalProductReviewFetcher.addProductReview(productToken, isProhibited = true)

        val productUpdate =
            BrandProductUpdate(token = productToken.id, lifecycleState = Product.LifecycleState.PUBLISHED)
        val errors = validator.validate(productUpdate, FieldMaskTree.Companion.allFields())

        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("lifecycleState")
            assertThat(error.type).isEqualTo(ProductValidationException.Type.PROHIBITED_PRODUCT)
        }
    }

    private class FakeInternalProductReviewFetcher : InternalProductReviewFetcher {
        private val productReviews = mutableMapOf<Token<PRODUCT>, Boolean>()

        fun addProductReview(productToken: Token<PRODUCT>, isProhibited: Boolean) {
            productReviews[productToken] = isProhibited
        }

        override fun hasUnpublishedAndHiddenProductReview(productToken: Token<PRODUCT>): Boolean {
            return productReviews[productToken] ?: false
        }
    }
}
