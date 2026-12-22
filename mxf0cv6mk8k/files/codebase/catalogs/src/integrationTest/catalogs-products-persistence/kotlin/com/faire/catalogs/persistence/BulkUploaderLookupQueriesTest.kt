package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.CatalogAccountUserQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.createImage
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.users.AccountUserEvent
import com.faire.users.AccountUserStatus
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Stoneware Vase"
private const val OTHER_PRODUCT_NAME = "Linen Napkin"
private const val IMAGE_URL = "https://cdn.faire.com/fastly/bulk-uploader-lookup.jpeg"
private const val OTHER_IMAGE_URL = "https://cdn.faire.com/fastly/bulk-uploader-lookup-other.jpeg"

private val ACCOUNT_USER_EVENT by eventIdentifier<Token<ACCOUNT_USER>, AccountUserEvent>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkUploaderLookupQueriesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `a non-deleted product with the name and preorder flag exists`() {
        seedProduct(brand, Product.LifecycleState.DRAFT, preorderable = false)

        assertThat(productWithNameExists(brand.token, PRODUCT_NAME, preorder = false)).isTrue()
        assertThat(productWithNameExists(brand.token, PRODUCT_NAME, preorder = true)).isFalse()
        assertThat(productWithNameExists(brand.token, OTHER_PRODUCT_NAME, preorder = false)).isFalse()
    }

    @Test
    fun `a soft deleted product or another brand's product does not count as an existing name`() {
        seedProduct(brand, Product.LifecycleState.SOFT_DELETED, preorderable = false)
        seedProduct(brandBuilderProvider.get().build(), Product.LifecycleState.PUBLISHED, preorderable = false)

        assertThat(productWithNameExists(brand.token, PRODUCT_NAME, preorder = false)).isFalse()
    }

    @Test
    fun `only published for sale products count as for sale products with the name`() {
        seedProduct(brand, Product.LifecycleState.DRAFT, preorderable = false)
        assertThat(anyForSaleWithName(PRODUCT_NAME)).isFalse()

        seedProduct(brand, Product.LifecycleState.PUBLISHED, preorderable = false)
        assertThat(anyForSaleWithName(PRODUCT_NAME)).isTrue()
    }

    @Test
    fun `a null or empty name never has for sale products`() {
        seedProduct(brand, Product.LifecycleState.PUBLISHED, preorderable = false)

        assertThat(anyForSaleWithName(null)).isFalse()
        assertThat(anyForSaleWithName("")).isFalse()
    }

    @Test
    fun `active user tokens of a brand exclude inactive users, other brands and account users with no user`() {
        val activeUser = Token.generate<USER>()
        seedAccountUser(activeUser, brand.token, AccountUserStatus.ACTIVE)
        seedAccountUser(Token.generate(), brand.token, AccountUserStatus.INACTIVE)
        seedAccountUser(Token.generate(), Token.generate(), AccountUserStatus.ACTIVE)
        seedAccountUser(userToken = null, brandToken = brand.token, status = AccountUserStatus.ACTIVE)

        assertThat(activeUserTokens()).containsExactly(activeUser)
    }

    @Test
    fun `a brand with no account users has no active user tokens`() {
        assertThat(activeUserTokens()).isEmpty()
    }

    @Test
    fun `an image is found by url only when one of the given users owns it`() {
        val owner = Token.generate<USER>()
        val imageEvent = serviceEventFixture.createImage(Image(url = IMAGE_URL), ownerUserToken = owner)

        assertThat(imageByUrl(IMAGE_URL, setOf(owner))?.token).isEqualTo(imageEvent.token)
        assertThat(imageByUrl(IMAGE_URL, setOf(Token.generate()))).isNull()
        assertThat(imageByUrl(OTHER_IMAGE_URL, setOf(owner))).isNull()
        assertThat(imageByUrl(IMAGE_URL, setOf())).isNull()
    }

    private fun seedProduct(forBrand: BrandEvent, lifecycleState: Product.LifecycleState, preorderable: Boolean) {
        productBuilderProvider.get()
            .setName(PRODUCT_NAME)
            .setLifecycleState(lifecycleState)
            .setPreorderable(preorderable)
            .build(forBrand)
    }

    private fun productWithNameExists(brandToken: Token<BRAND>, name: String, preorder: Boolean): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.productWithNameExistsForBrand(session, brandToken, name, preorder)
        }
    }

    private fun anyForSaleWithName(name: String?): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.anyForSaleProductsWithName(session, brand.token, name)
        }
    }

    private fun activeUserTokens(): Set<Token<USER>> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogAccountUserQueries.findActiveUserTokensByBrandToken(session, brand.token)
        }
    }

    private fun seedAccountUser(userToken: Token<USER>?, brandToken: Token<BRAND>, status: AccountUserStatus) {
        val accountUserToken = Token.generate<ACCOUNT_USER>()
        serviceEventFixture.createEvent(ACCOUNT_USER_EVENT, accountUserToken) {
            AccountUserEvent(
                id = 0,
                token = accountUserToken,
                userToken = userToken,
                retailerToken = null,
                brandToken = brandToken,
                version = 1,
                status = status,
                createdAt = serviceEventFixture.clock.currentDateTime(),
                updatedAt = serviceEventFixture.clock.currentDateTime(),
            )
        }
    }

    private fun imageByUrl(url: String, ownerUserTokens: Set<Token<USER>>) =
        transactor.callPrimaryReadOnly { session ->
            ImageQueries.singleByUrlForOwnerTokensOrNull(session, url.toHttpUrl(), ownerUserTokens)
        }
}
