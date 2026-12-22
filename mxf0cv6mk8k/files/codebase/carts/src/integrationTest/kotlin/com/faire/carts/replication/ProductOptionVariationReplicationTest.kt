package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.persistence.DbProductOptionVariationTable
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductOptionVariationReplicationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `two variations create two rows with the right name, value, type, and both string ids`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorNameStringId = LocalizableStringIdentifier.generate()
        val colorValueStringId = LocalizableStringIdentifier.generate()
        val sizeNameStringId = LocalizableStringIdentifier.generate()
        val sizeValueStringId = LocalizableStringIdentifier.generate()

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(
                        name = "Color",
                        value = "Red",
                        type = ProductVariationType.COLOR,
                        nameLocalizableStringId = colorNameStringId,
                        valueLocalizableStringId = colorValueStringId,
                    ),
                    ProductOptionEvent.ProductVariation(
                        name = "Size",
                        value = "Small",
                        type = ProductVariationType.SIZE,
                        nameLocalizableStringId = sizeNameStringId,
                        valueLocalizableStringId = sizeValueStringId,
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val rows = getVariations(session, productOption.token)
            assertThat(rows).hasSize(2)

            val colorRow = rows.single { it.cid.name == "Color" }
            assertThat(colorRow.cid.value).isEqualTo("Red")
            assertThat(colorRow.type).isEqualTo(ProductVariationType.COLOR)
            assertThat(colorRow.nameLocalizableStringId).isEqualTo(colorNameStringId)
            assertThat(colorRow.valueLocalizableStringId).isEqualTo(colorValueStringId)

            val sizeRow = rows.single { it.cid.name == "Size" }
            assertThat(sizeRow.cid.value).isEqualTo("Small")
            assertThat(sizeRow.type).isEqualTo(ProductVariationType.SIZE)
            assertThat(sizeRow.nameLocalizableStringId).isEqualTo(sizeNameStringId)
            assertThat(sizeRow.valueLocalizableStringId).isEqualTo(sizeValueStringId)
        }
    }

    @Test
    fun `a changed variation value updates the existing row rather than inserting`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Red", type = ProductVariationType.COLOR),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val rows = getVariations(session, productOption.token)
            assertThat(rows).hasSize(1)
            assertThat(rows.single().cid.value).isEqualTo("Red")
        }

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Blue", type = ProductVariationType.COLOR),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val rows = getVariations(session, productOption.token)
            assertThat(rows).hasSize(1)
            assertThat(rows.single().cid.name).isEqualTo("Color")
            assertThat(rows.single().cid.value).isEqualTo("Blue")
        }
    }

    @Test
    fun `a dropped variation deletes that row`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Red", type = ProductVariationType.COLOR),
                    ProductOptionEvent.ProductVariation(name = "Size", value = "Small", type = ProductVariationType.SIZE),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(getVariations(session, productOption.token)).hasSize(2)
        }

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Size", value = "Small", type = ProductVariationType.SIZE),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val rows = getVariations(session, productOption.token)
            assertThat(rows).hasSize(1)
            assertThat(rows.single().cid.name).isEqualTo("Size")
        }
    }

    @Test
    fun `a variation with null type and both null string ids replicates`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(
                        name = "Material",
                        value = "Polyester",
                        type = null,
                        nameLocalizableStringId = null,
                        valueLocalizableStringId = null,
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val row = getVariations(session, productOption.token).single()
            assertThat(row.cid.name).isEqualTo("Material")
            assertThat(row.cid.value).isEqualTo("Polyester")
            assertThat(row.type).isNotEqualTo(ProductVariationType.SIZE)
            assertThat(row.nameLocalizableStringId).isNull()
            assertThat(row.valueLocalizableStringId).isNull()
        }
    }

    @Test
    fun `the existing product_option_localized_variation_fields rows are still written by the same event`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Red", type = ProductVariationType.COLOR),
                ),
                variationFieldsByLocale = mapOf(
                    ENGLISH to VariationFields(styleName = "Red", styleGroupName = ""),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(getVariations(session, productOption.token)).hasSize(1)

            val localizedFieldsRows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption.token)
            }.list()
            assertThat(localizedFieldsRows).hasSize(1)
            assertThat(localizedFieldsRows.single().cid.localeId).isEqualTo(ENGLISH)
            assertThat(localizedFieldsRows.single().styleName).isEqualTo("Red")
        }
    }

    private fun getVariations(session: ReadSession, productOptionToken: Token<PRODUCT_OPTION>) =
        session.createYawnCriteria(DbProductOptionVariationTable) { variations ->
            addEq(variations.cid.productOptionToken, productOptionToken)
        }.list()
}
