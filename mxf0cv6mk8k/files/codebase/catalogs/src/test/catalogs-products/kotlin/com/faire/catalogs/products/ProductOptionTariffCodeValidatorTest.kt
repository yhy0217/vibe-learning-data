package com.faire.catalogs.products

import com.faire.api.isServiceException
import com.faire.catalogs.products.service.ProductOptionTariffCodeValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException.Type.OPTION_TARIFF_CODE_INVALID
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.taxes.TariffCodeValidator
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val VALID_TARIFF_CODE = "111111"
private const val INVALID_TARIFF_CODE = "222222"
private const val CURRENT_TARIFF_CODE = "333333"

@TagProductArea(ProductArea.TARIFF_CODES)
internal class ProductOptionTariffCodeValidatorTest {

    private val validator = ProductOptionTariffCodeValidator(
        tariffCodeValidator = StubTariffCodeValidator(invalidHs6Codes = setOf(INVALID_TARIFF_CODE)),
        stringTranslator = NoopStringTranslator(),
    )

    private fun validate(option: BrandProductOptionUpdate): String? = validator.validateTariffCode(
        option = option,
        currentTariffCode = CURRENT_TARIFF_CODE,
        validatedTariffCodes = validator.validateTariffCodes(listOf(option)),
    )

    @Test
    fun `an empty tariff code clears the code`() {
        val option = BrandProductOptionUpdate(tariffCode = "")

        val tariffCode = validate(option)

        assertThat(tariffCode).isNull()
    }

    @Test
    fun `a valid tariff code is normalized`() {
        val option = BrandProductOptionUpdate(tariffCode = "1111.11.0050")

        val tariffCode = validate(option)

        assertThat(tariffCode).isEqualTo(VALID_TARIFF_CODE)
    }

    @Test
    fun `an invalid tariff code is rejected`() {
        val option = BrandProductOptionUpdate(tariffCode = INVALID_TARIFF_CODE)

        assertThatThrownBy {
            validate(option)
        }.isServiceException(OPTION_TARIFF_CODE_INVALID)
    }

    @Test
    fun `an option being deleted keeps its current code when the submitted code is invalid`() {
        val option = BrandProductOptionUpdate(
            tariffCode = INVALID_TARIFF_CODE,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )

        val tariffCode = validate(option)

        assertThat(tariffCode).isEqualTo(CURRENT_TARIFF_CODE)
    }

    @Test
    fun `an option being deleted still takes a valid submitted code`() {
        val option = BrandProductOptionUpdate(
            tariffCode = VALID_TARIFF_CODE,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )

        val tariffCode = validate(option)

        assertThat(tariffCode).isEqualTo(VALID_TARIFF_CODE)
    }

    @Test
    fun `codes for all options are checked together, skipping options without a code`() {
        val options = listOf(
            BrandProductOptionUpdate(tariffCode = "1111.11"),
            BrandProductOptionUpdate(tariffCode = INVALID_TARIFF_CODE),
            BrandProductOptionUpdate(tariffCode = ""),
            BrandProductOptionUpdate(),
        )

        assertThat(validator.validateTariffCodes(options)).containsExactlyEntriesOf(
            mapOf("1111.11" to VALID_TARIFF_CODE, INVALID_TARIFF_CODE to null),
        )
    }
}

private class StubTariffCodeValidator(private val invalidHs6Codes: Set<String>) : TariffCodeValidator {
    override fun normalizeHs6Code(hs6Code: String): String = hs6Code.filter { it.isDigit() }.take(6)

    override fun normalizeNullableHs6Code(hs6Code: String?): String? = hs6Code?.let { normalizeHs6Code(it) }

    override fun validateAll(hs6Codes: Collection<String>): Map<String, String?> = hs6Codes.associateWith { code ->
        normalizeHs6Code(code).takeIf { it.length == 6 && it !in invalidHs6Codes }
    }
}
