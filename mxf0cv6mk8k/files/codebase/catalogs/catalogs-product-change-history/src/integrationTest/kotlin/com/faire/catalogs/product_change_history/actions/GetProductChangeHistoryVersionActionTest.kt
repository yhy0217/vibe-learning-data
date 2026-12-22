package com.faire.catalogs.product_change_history.actions

import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.product_change_history.ProductChangeHistoryTestHelper
import com.faire.catalogs.product_change_history.getProductChangeHistoryVersion
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class GetProductChangeHistoryVersionActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productChangeHistoryTestHelper: ProductChangeHistoryTestHelper

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUserTester = brandUserTesterFactory.signUp(brand)
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `throws 404 when brand does not own product`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = productBuilderProvider.get().build(otherBrand)
        val otherBrandProductToken = otherBrandProduct.token!!.toToken<PRODUCT>()

        assertThatThrownBy {
            brandUserTester.getProductChangeHistoryVersion(
                productToken = otherBrandProductToken,
                versionId = "some-version-id",
            )
        }.isNotFound()
    }

    @Test
    fun `throws 401 when anonymous user tries to access product change history version`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        assertThatThrownBy {
            anonymousUser.getProductChangeHistoryVersion(
                brandToken = brandToken,
                productToken = productToken,
                versionId = "some-version-id",
            )
        }.isUnauthorized()
    }

    @Test
    fun `correctly transforms price field changes`() {
        val priceId = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductOptionTable) { option ->
                addEq(option.productToken, productToken)
            }.list().first().prices.first().id
        }

        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "wholesalePrice",
            fieldType = WHOLESALE_PRICE,
            beforeValue = 1000L,
            afterValue = 1500L,
            entityIdentifier = priceId.toString(),
        )

        val response = brandUserTester.getProductChangeHistoryVersion(
            productToken = productToken,
            versionId = "version-1",
        )

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        val fieldChange = response.changeVersion!!.fieldChanges.first()
        assertThat(fieldChange.fieldType).isEqualTo(WHOLESALE_PRICE)
        assertThat(fieldChange.priceChange).isNotNull()
        assertThat(fieldChange.priceChange!!.oldValue).isEqualTo(
            FaireMoney(
                amountCents = 1000,
                currency = CurrencyUnit.USD.name,
            ),
        )
        assertThat(fieldChange.priceChange!!.newValue).isEqualTo(
            FaireMoney(
                amountCents = 1500,
                currency = CurrencyUnit.USD.name,
            ),
        )
    }

    @Test
    fun `correctly transforms retail price field changes`() {
        val priceId = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductOptionTable) { option ->
                addEq(option.productToken, productToken)
            }.list().first().prices.first().id
        }

        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "retailPrice",
            fieldType = RETAIL_PRICE,
            beforeValue = 2000L,
            afterValue = 2500L,
            entityIdentifier = priceId.toString(),
        )

        val response = brandUserTester.getProductChangeHistoryVersion(
            productToken = productToken,
            versionId = "version-1",
        )

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        val fieldChange = response.changeVersion!!.fieldChanges.first()
        assertThat(fieldChange.fieldType).isEqualTo(RETAIL_PRICE)
        assertThat(fieldChange.priceChange).isNotNull()
        assertThat(fieldChange.priceChange!!.oldValue).isEqualTo(
            FaireMoney(
                amountCents = 2000,
                currency = CurrencyUnit.USD.name,
            ),
        )
        assertThat(fieldChange.priceChange!!.newValue).isEqualTo(
            FaireMoney(
                amountCents = 2500,
                currency = CurrencyUnit.USD.name,
            ),
        )
    }

    @Test
    fun `populates actor field with user when change is made by user`() {
        val userToken = brandUserTester.basicUser.token

        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "lifecycleState",
            beforeValue = DRAFT,
            afterValue = PUBLISHED,
            changeUserToken = userToken!!.toToken(),
        )

        val response = brandUserTester.getProductChangeHistoryVersion(
            productToken = productToken,
            versionId = "version-1",
        )

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.actor).isNotNull()
        assertThat(response.changeVersion!!.actor!!.user!!.userToken).isEqualTo(userToken)
    }
}
