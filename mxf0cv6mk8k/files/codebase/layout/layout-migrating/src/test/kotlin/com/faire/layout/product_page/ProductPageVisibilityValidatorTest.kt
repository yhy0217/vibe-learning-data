package com.faire.layout.product_page

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageVisibilityValidatorTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val nonPreviewSessions = listOf<SessionData>(
        FakeLoggedOutSessionData,
        FakeRetailerSessionData(Token.generate<RETAILER>()),
        FakeBrandSessionData(Token.generate<BRAND>()),
    )
    private val previewSessions = listOf<SessionData>(FakeBrandSessionData(brandToken), FakeFaireWorkerSessionData)

    @Test
    fun `published product is visible to logged-out, retailer and other-brand sessions`() {
        assertThat(nonPreviewSessions).allSatisfy { session ->
            assertThatCode { requireProductVisible(session, LifecycleState.PUBLISHED) }.doesNotThrowAnyException()
        }
    }

    @ParameterizedTest
    @EnumSource(LifecycleState::class, names = ["DRAFT", "UNPUBLISHED", "SOFT_DELETED"])
    fun `hidden product is not found for logged-out, retailer and other-brand sessions`(state: LifecycleState) {
        assertThat(nonPreviewSessions).allSatisfy { session ->
            assertThatThrownBy { requireProductVisible(session, state) }.isNotFound()
        }
    }

    @ParameterizedTest
    @EnumSource(LifecycleState::class, names = ["DRAFT", "UNPUBLISHED"])
    fun `draft and unpublished products are visible to their own brand and Faire workers`(state: LifecycleState) {
        assertThat(previewSessions).allSatisfy { session ->
            assertThatCode { requireProductVisible(session, state) }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `soft-deleted product is not found for its own brand or Faire workers`() {
        assertThat(previewSessions).allSatisfy { session ->
            assertThatThrownBy { requireProductVisible(session, LifecycleState.SOFT_DELETED) }.isNotFound()
        }
    }

    @Test
    fun `product without a lifecycle state is not found`() {
        assertThatThrownBy {
            ProductPageVisibilityValidator.requireProductVisible(
                sessionData = FakeFaireWorkerSessionData,
                productToken = productToken,
                product = LayoutProduct(token = productToken.id, brandToken = brandToken.id),
            )
        }.isNotFound()
    }

    @Test
    fun `active brand is visible to logged-out, retailer and other-brand sessions`() {
        assertThat(nonPreviewSessions).allSatisfy { session ->
            assertThatCode { requireBrandVisible(session, active = true) }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `inactive brand is not found for logged-out, retailer and other-brand sessions`() {
        assertThat(nonPreviewSessions).allSatisfy { session ->
            assertThatThrownBy { requireBrandVisible(session, active = false) }.isNotFound()
        }
    }

    @Test
    fun `inactive brand is visible to itself and Faire workers`() {
        assertThat(previewSessions).allSatisfy { session ->
            assertThatCode { requireBrandVisible(session, active = false) }.doesNotThrowAnyException()
        }
    }

    private fun requireProductVisible(session: SessionData, state: LifecycleState) {
        ProductPageVisibilityValidator.requireProductVisible(
            sessionData = session,
            productToken = productToken,
            product = LayoutProduct(token = productToken.id, brandToken = brandToken.id, lifecycleState = state),
        )
    }

    private fun requireBrandVisible(session: SessionData, active: Boolean) {
        ProductPageVisibilityValidator.requireBrandVisible(
            sessionData = session,
            productToken = productToken,
            brand = LayoutBrand(token = brandToken.id, active = active),
        )
    }

    private data object FakeFaireWorkerSessionData : FakeSessionData(
        userRoles = setOf(),
        type = SessionData.SessionType.USER,
    ) {
        override val isFaireWorker: Boolean = true
    }
}
