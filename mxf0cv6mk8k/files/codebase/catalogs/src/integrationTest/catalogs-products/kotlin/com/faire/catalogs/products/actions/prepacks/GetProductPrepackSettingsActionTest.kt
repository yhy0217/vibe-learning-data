package com.faire.catalogs.products.actions.prepacks

import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.getProductPrepackSettings
import com.faire.catalogs.products.upsertProductPrepackSettings
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.UpsertProductPrepackSettingsRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class GetProductPrepackSettingsActionTest {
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

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var anonymousUser: AnonymousUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var testProductToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUserTester = brandUserTesterFactory.signUp(brand)
        anonymousUser = anonymousUserTesterFactory.create()
        val testProduct = productBuilderProvider.get().build(brand)
        testProductToken = testProduct.token!!.toToken()
    }

    @Test
    fun `returns true when no settings row exists`() {
        val response = brandUserTester.getProductPrepackSettings(
            brandToken = brandToken,
            productToken = testProductToken,
        )

        with(response.productPrepackSettings!!) {
            assertThat(productToken).isEqualTo(testProductToken.id)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isTrue()
        }
    }

    @Test
    fun `returns settings after upsert`() {
        brandUserTester.upsertProductPrepackSettings(
            brandToken = brandToken,
            productToken = testProductToken,
            request = UpsertProductPrepackSettingsRequest(
                enableOpenSizingForUnpublishedPrePacks = false,
            ),
        )

        val response = brandUserTester.getProductPrepackSettings(
            brandToken = brandToken,
            productToken = testProductToken,
        )

        with(response.productPrepackSettings!!) {
            assertThat(productToken).isEqualTo(testProductToken.id)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isFalse()
        }
    }

    @Test
    fun `throws 404 when brand does not own product`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = productBuilderProvider.get().build(otherBrand)
        val otherBrandProductToken = otherBrandProduct.token!!.toToken<PRODUCT>()

        assertThatThrownBy {
            brandUserTester.getProductPrepackSettings(
                brandToken = brandToken,
                productToken = otherBrandProductToken,
            )
        }.isNotFound()
    }

    @Test
    fun `throws 404 when anonymous user calls the action`() {
        assertThatThrownBy {
            anonymousUser.getProductPrepackSettings(
                brandToken = brandToken,
                productToken = testProductToken,
            )
        }.isNotFound()
    }
}
