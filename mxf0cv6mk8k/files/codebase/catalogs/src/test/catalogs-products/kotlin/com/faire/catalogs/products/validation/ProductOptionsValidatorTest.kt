package com.faire.catalogs.products.validation

import com.faire.api.ApiException
import com.faire.api.isBadRequest
import com.faire.api.isIllegalStateException
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator
import com.faire.catalogs.products.service.ProductValidator.ValidationFor
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ProductOptionsValidator
import com.faire.catalogs.products.validation.service.toValidatedProductDataBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.NoopStringTranslator
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKeyClassResolver
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.entityset.EntitySet
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INCORRECT_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.OPTION_TARIFF_CODE_TOO_LONG
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.protobuf.faire.FieldMask
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val INVALID_PRICE_MESSAGE = "must specify wholesalePrice and retailPrice together"

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductOptionsValidatorTest {

    private val productFetcher: CatalogProductFetcher = mockk(relaxed = true)
    private val wireAdapter: WireAdapter = mockk(relaxed = true)

    @Test
    fun `collects validation errors across all option validators and options in order`() {
        val firstOptionToken = Token.generate<PRODUCT_OPTION>().id
        val secondOptionToken = Token.generate<PRODUCT_OPTION>().id
        val gtinErrorFirstOption = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val gtinErrorSecondOption = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val priceBadRequestFirstOption = ApiException.badRequest(INVALID_PRICE_MESSAGE)
        val tariffErrorSecondOption = ProductValidationException(type = OPTION_TARIFF_CODE_TOO_LONG)

        val gtinValidator = FakeOptionValidator { ctx ->
            if (ctx.productOptionUpdate.token == firstOptionToken) {
                BrandProductUpdateValidationErrors(listOf(gtinErrorFirstOption))
            } else {
                BrandProductUpdateValidationErrors(listOf(gtinErrorSecondOption))
            }
        }
        val priceValidator = FakeOptionValidator { ctx ->
            if (ctx.productOptionUpdate.token == firstOptionToken) {
                throw priceBadRequestFirstOption
            }
            BrandProductUpdateValidationErrors(listOf())
        }
        val tariffValidator = FakeOptionValidator { ctx ->
            if (ctx.productOptionUpdate.token == secondOptionToken) {
                BrandProductUpdateValidationErrors(listOf(tariffErrorSecondOption))
            } else {
                BrandProductUpdateValidationErrors(listOf())
            }
        }

        val validator = buildValidator(
            transactor = singleAttemptTransactor(),
            optionValidators = linkedSetOf(gtinValidator, priceValidator, tariffValidator),
        )
        val context = validationContext(
            options = listOf(
                BrandProductOptionUpdate(token = firstOptionToken),
                BrandProductOptionUpdate(token = secondOptionToken),
            ),
        )

        val result = validator.validateAndCollect(context)

        with(result) {
            assertThat(orderedErrors).containsExactly(
                gtinErrorFirstOption,
                priceBadRequestFirstOption,
                gtinErrorSecondOption,
                tariffErrorSecondOption,
            )
            assertThat(validationErrors).containsExactly(
                gtinErrorFirstOption,
                gtinErrorSecondOption,
                tariffErrorSecondOption,
            )
            assertThat(badRequestExceptions).containsExactly(priceBadRequestFirstOption)
        }
        assertThat(context.validatedProductDataBuilder.build().validatedOptions).hasSize(2)
    }

    @Test
    fun `propagates non-validation exception and avoids duplicating errors across transactor retries`() {
        val optionToken = Token.generate<PRODUCT_OPTION>().id
        val gtinError = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        var attempts = 0
        val retryingTransactor = FakeCountingTransactor(retryOnceOnIllegalState = true)

        val gtinValidator = FakeOptionValidator {
            BrandProductUpdateValidationErrors(listOf(gtinError))
        }
        val flakyValidator = FakeOptionValidator {
            attempts += 1
            if (attempts == 1) {
                throw IllegalStateException("retryable read error")
            }
            BrandProductUpdateValidationErrors(listOf())
        }

        val validator = buildValidator(
            transactor = retryingTransactor,
            optionValidators = linkedSetOf(gtinValidator, flakyValidator),
        )

        val result = validator.validateAndCollect(
            validationContext(options = listOf(BrandProductOptionUpdate(token = optionToken))),
        )

        assertThat(attempts).isEqualTo(2)
        assertThat(result.orderedErrors).containsExactly(gtinError)
    }

    @Test
    fun `propagates unexpected runtime error immediately without catching`() {
        val optionToken = Token.generate<PRODUCT_OPTION>().id
        var ranSecondValidator = false
        val failingValidator = FakeOptionValidator {
            throw IllegalStateException("unexpected validator crash")
        }
        val secondValidator = FakeOptionValidator {
            ranSecondValidator = true
            BrandProductUpdateValidationErrors(listOf())
        }
        val validator = buildValidator(
            transactor = singleAttemptTransactor(),
            optionValidators = linkedSetOf(failingValidator, secondValidator),
        )

        assertThatThrownBy {
            validator.validateAndCollect(
                validationContext(options = listOf(BrandProductOptionUpdate(token = optionToken))),
            )
        }.isIllegalStateException("unexpected validator crash")

        assertThat(ranSecondValidator).isFalse()
    }

    @Test
    fun `validate forwards validation errors and throws when a bad request exception is collected`() {
        val optionToken = Token.generate<PRODUCT_OPTION>().id
        val gtinError = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val tariffError = ProductValidationException(type = OPTION_TARIFF_CODE_TOO_LONG)
        val badRequest = ApiException.badRequest(INVALID_PRICE_MESSAGE)

        val validatorWithoutBadRequest = buildValidator(
            transactor = singleAttemptTransactor(),
            optionValidators = linkedSetOf(
                FakeOptionValidator { BrandProductUpdateValidationErrors(listOf(gtinError)) },
                FakeOptionValidator { BrandProductUpdateValidationErrors(listOf(tariffError)) },
            ),
        )
        val errors = validatorWithoutBadRequest.validate(
            validationContext(options = listOf(BrandProductOptionUpdate(token = optionToken))),
        )
        assertThat(errors.toList()).containsExactly(gtinError, tariffError)

        val validatorWithBadRequest = buildValidator(
            transactor = singleAttemptTransactor(),
            optionValidators = linkedSetOf(
                FakeOptionValidator { throw badRequest },
                FakeOptionValidator { BrandProductUpdateValidationErrors(listOf(tariffError)) },
            ),
        )
        assertThatThrownBy {
            validatorWithBadRequest.validate(
                validationContext(options = listOf(BrandProductOptionUpdate(token = optionToken))),
            )
        }
            .isSameAs(badRequest)
            .isBadRequest(INVALID_PRICE_MESSAGE)
            .satisfies({ thrown ->
                assertThat(thrown.suppressed).containsExactly(tariffError)
            })
    }

    @Test
    fun `validateAndCollect skips primary read when options are unmasked or empty`() {
        val transactor = FakeCountingTransactor()
        val validator = buildValidator(
            transactor = transactor,
            optionValidators = linkedSetOf(),
        )

        val unmaskedResult = validator.validateAndCollect(
            validationContext(
                options = listOf(BrandProductOptionUpdate(token = Token.generate<PRODUCT_OPTION>().id)),
                updateMask = FieldMaskTree.create(FieldMask(paths = listOf("name"))),
            ),
        )
        assertThat(unmaskedResult.hasErrors).isFalse()

        val emptyOptionsContext = validationContext(options = listOf())
        val emptyOptionsResult = validator.validateAndCollect(emptyOptionsContext)
        assertThat(emptyOptionsResult.hasErrors).isFalse()
        assertThat(emptyOptionsContext.validatedProductDataBuilder.build().validatedOptions).isEmpty()

        assertThat(transactor.primaryReadOnlyCallCount).isEqualTo(0)
    }

    private fun buildValidator(
        transactor: Transactor,
        optionValidators: Set<BrandProductOptionUpdateValidator>,
    ): ProductOptionsValidator {
        return ProductOptionsValidator(
            productFetcher = productFetcher,
            productOptionValidators = optionValidators,
            transactor = transactor,
            wireAdapter = wireAdapter,
            stringTranslator = NoopStringTranslator(),
        )
    }

    private fun singleAttemptTransactor(): Transactor = FakeCountingTransactor()

    private fun validationContext(
        options: List<BrandProductOptionUpdate>,
        updateMask: FieldMaskTree<BrandProductUpdate> = FieldMaskTree.allFields(),
    ): BrandProductUpdateValidator.ValidationContext {
        val productUpdate = BrandProductUpdate(
            brandToken = Token.generate<BRAND>().id,
            options = options,
        )
        return BrandProductUpdateValidator.ValidationContext(
            productUpdate = productUpdate,
            updateMask = updateMask,
            validationFor = ValidationFor.PRE_CREATE,
            productCreationSource = null,
            validatedProductDataBuilder = productUpdate.toValidatedProductDataBuilder(),
        )
    }

    private class FakeCountingTransactor(
        private val retryOnceOnIllegalState: Boolean = false,
    ) : Transactor {
        var primaryReadOnlyCallCount: Int = 0
            private set

        override fun inTransaction(): Boolean = false

        override fun inWritableTransaction(): Boolean = error("Not implemented")

        override fun inReadOnlyTransaction(): Boolean = error("Not implemented")

        override fun inFollowerReadTransaction(): Boolean = error("Not implemented")

        override fun <T> callPrimary(retryStrategy: TransactionRetryStrategy, block: KSessionCall<T>): T {
            error("Not implemented")
        }

        override fun <T> callPrimaryReadOnly(
            retryStrategy: TransactionRetryStrategy,
            block: KReadOnlySessionCall<T>,
        ): T {
            primaryReadOnlyCallCount += 1
            val readSession = mockk<ReadSession>(relaxed = true)
            return if (retryOnceOnIllegalState) {
                try {
                    block(readSession)
                } catch (_: IllegalStateException) {
                    block(readSession)
                }
            } else {
                block(readSession)
            }
        }

        override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T = error("Not implemented")

        override fun <T> callFollowerReadOnly(block: KReadOnlySessionCall<T>): T = error("Not implemented")

        override fun joinReadWrite(): WriteSession? = null

        override fun joinReadOnly(): ReadSession? = null

        override fun entitySet(): EntitySet = error("Not implemented")

        override fun serializablePrimaryKeyClassResolver(): SerializablePrimaryKeyClassResolver {
            error("Not implemented")
        }
    }

    private class FakeOptionValidator(
        private val onValidate: (BrandProductOptionUpdateValidator.ValidationContext) -> BrandProductUpdateValidationErrors,
    ) : BrandProductOptionUpdateValidator {
        override fun validate(
            validationContext: BrandProductOptionUpdateValidator.ValidationContext,
        ): BrandProductUpdateValidationErrors = onValidate(validationContext)
    }
}
