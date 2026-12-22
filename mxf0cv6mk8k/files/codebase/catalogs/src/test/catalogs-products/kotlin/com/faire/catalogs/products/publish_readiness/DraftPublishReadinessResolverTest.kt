package com.faire.catalogs.products.publish_readiness

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.publish_readiness.service.DraftPublishReadinessResolver
import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.validation.service.ProductValidationResult
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessResolverTest {
    private val session: ReadSession = mockk()
    private val transactor: Transactor = mockk {
        every { callPrimaryReadOnly<Map<Token<PRODUCT>, *>>(any(), any()) } answers {
            secondArg<KReadOnlySessionCall<Map<Token<PRODUCT>, *>>>().invoke(session)
        }
    }
    private val wireAdapter: WireAdapter = mockk()
    private val productValidator: ProductValidator = mockk()
    private val resolver = DraftPublishReadinessResolver(transactor, wireAdapter, productValidator)

    @BeforeEach
    fun setUp() {
        mockkObject(ProductQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductQueries)
    }

    @Test
    fun `resolves each draft on its own and reports one whose validation fails unexpectedly`() {
        val readyDraft = draftValidatedAs { ProductValidationResult.EMPTY }
        val draftMissingInfo = draftValidatedAs { resultWithError() }
        val draftFailingValidation = draftValidatedAs { throw missingImageError() }
        val draftWhoseValidationThrows = draftValidatedAs { throw IllegalStateException("unexpected") }
        val drafts = listOf(readyDraft, draftMissingInfo, draftFailingValidation, draftWhoseValidationThrows)
        val dbDrafts = drafts.map { token -> mockk<DbCatalogProduct> { every { this@mockk.token } returns token } }
        for (dbDraft in dbDrafts) {
            every { wireAdapter.toWire(dbDraft) } returns Product(token = dbDraft.token.id)
        }
        every { ProductQueries.findDraftsByTokens(session, drafts) } returns dbDrafts

        val resolution = resolver.resolve(drafts)

        assertThat(resolution.readinessByDraftToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(readyDraft to true, draftMissingInfo to false, draftFailingValidation to false),
        )
        assertThat(resolution.unresolvedDraftTokens).containsExactly(draftWhoseValidationThrows)
    }

    @ParameterizedTest
    @MethodSource("optionStatesInPublishAttempt")
    fun `publishes a draft's option only when it is the only non-deleted one`(
        storedStateByOptionToken: Map<String, LifecycleState>,
        attemptedStateByOptionToken: Map<String, LifecycleState>,
    ) {
        val draft = Token.generate<PRODUCT>()
        val dbDraft = mockk<DbCatalogProduct> { every { token } returns draft }
        every { wireAdapter.toWire(dbDraft) } returns Product(
            token = draft.id,
            options = storedStateByOptionToken.map { (optionToken, state) ->
                ProductOption(token = optionToken, lifecycleState = state)
            },
        )
        every { ProductQueries.findDraftsByTokens(session, listOf(draft)) } returns listOf(dbDraft)
        every {
            productValidator.validateProductPostUpdateWithResult(
                product = match { attempt ->
                    attempt.options.associate { it.token to it.lifecycleState } == attemptedStateByOptionToken
                },
                productCreationSource = any(),
                validatesExpiredOrderabilityDates = any(),
            )
        } returns ProductValidationResult.EMPTY

        assertThat(resolver.resolve(listOf(draft)).readinessByDraftToken).containsExactlyEntriesOf(mapOf(draft to true))
    }

    private fun draftValidatedAs(validation: () -> ProductValidationResult): Token<PRODUCT> {
        val token = Token.generate<PRODUCT>()
        every {
            productValidator.validateProductPostUpdateWithResult(
                product = match { it.token == token.id },
                productCreationSource = any(),
                validatesExpiredOrderabilityDates = any(),
            )
        } answers { validation() }
        return token
    }

    private fun missingImageError(): ProductValidationException = ProductValidationException(
        type = ProductValidationException.Type.PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE,
        fieldName = "images",
    )

    private fun resultWithError(): ProductValidationResult {
        val error = missingImageError()
        return ProductValidationResult(
            validationErrors = listOf(error),
            badRequestExceptions = listOf(),
            orderedErrors = listOf(error),
        )
    }

    companion object {
        @JvmStatic
        fun optionStatesInPublishAttempt(): List<Arguments> = listOf(
            Arguments.of(
                mapOf("po_live" to DRAFT, "po_deleted" to SOFT_DELETED),
                mapOf("po_live" to PUBLISHED, "po_deleted" to SOFT_DELETED),
            ),
            Arguments.of(
                mapOf("po_first" to DRAFT, "po_second" to DRAFT),
                mapOf("po_first" to DRAFT, "po_second" to DRAFT),
            ),
        )
    }
}
