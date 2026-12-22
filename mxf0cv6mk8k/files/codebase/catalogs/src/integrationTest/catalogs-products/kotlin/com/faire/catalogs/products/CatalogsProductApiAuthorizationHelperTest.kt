package com.faire.catalogs.products

import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiAuthorizationHelperTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var authorizationHelper: ProductApiAuthorizationHelper

    @Inject
    private lateinit var sessionDataProvider: SessionDataProvider

    @Test
    fun `checkCallerAccessToProduct throws a not found exception when the product is not found`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)

        brandUser.inSession {
            assertThatThrownBy {
                authorizationHelper.checkCallerAccessToProduct("p_not_found".toToken(), sessionDataProvider.getOrThrow())
            }.isNotFound()
        }
    }

    @Test
    fun `checkCallerAccessToProduct a brand cannot access another brand's products`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get().build(anotherBrand)

        brandUser.inSession {
            assertThatThrownBy {
                authorizationHelper.checkCallerAccessToProduct(anotherBrandProduct.token!!.toToken(), sessionDataProvider.getOrThrow())
            }.isNotFound()
        }
    }

    @Test
    fun `checkCallerAccessToProduct a brand can access its own products`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get().build(brand)

        brandUser.inSession {
            assertThatNoException().isThrownBy {
                authorizationHelper.checkCallerAccessToProduct(product.token!!.toToken(), sessionDataProvider.getOrThrow())
            }
        }
    }

    @Test
    fun `checkCallerAccessToProduct an employee impersonating a brand can access the brand's products`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val adminUser = adminUserTesterFactory.create()
        val impersonatedBrandUser = adminUser.impersonate(brand)

        impersonatedBrandUser.inSession {
            assertThatNoException().isThrownBy {
                authorizationHelper.checkCallerAccessToProduct(product.token!!.toToken(), sessionDataProvider.getOrThrow())
            }
        }
    }

    @Test
    fun `checkCallerAccessToProduct an employee impersonating a brand cannot access another brand's products`() {
        val brand = brandBuilderProvider.get().build()
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get().build(anotherBrand)

        val adminUser = adminUserTesterFactory.create()
        val impersonatedBrandUser = adminUser.impersonate(brand)

        impersonatedBrandUser.inSession {
            assertThatThrownBy {
                authorizationHelper.checkCallerAccessToProduct(anotherBrandProduct.token!!.toToken(), sessionDataProvider.getOrThrow())
            }.isNotFound()
        }
    }

    @Test
    fun `checkCallerAccessToProduct an employee can access any products when editing as a brand`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get().build(anotherBrand)
        val adminUser = adminUserTesterFactory.create()

        adminUser.editingAsBrand(brand) {
            adminUser.inSession {
                assertThatNoException().isThrownBy {
                    authorizationHelper.checkCallerAccessToProduct(product.token!!.toToken(), sessionDataProvider.getOrThrow())
                    authorizationHelper.checkCallerAccessToProduct(anotherBrandProduct.token!!.toToken(), sessionDataProvider.getOrThrow())
                }
            }
        }
    }

    @Test
    fun `checkCallerAccessToProduct an employee can access any products when not editing as a brand nor impersonating`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get().build(anotherBrand)
        val adminUser = adminUserTesterFactory.create()

        adminUser.inSession {
            assertThatNoException().isThrownBy {
                authorizationHelper.checkCallerAccessToProduct(product.token!!.toToken(), sessionDataProvider.getOrThrow())
                authorizationHelper.checkCallerAccessToProduct(anotherBrandProduct.token!!.toToken(), sessionDataProvider.getOrThrow())
            }
        }
    }
}
