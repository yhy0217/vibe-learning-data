package com.faire.prepack

import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.pdp.BackendProductPageModule
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildReplicated
import com.faire.product.getRetailerPdpResponseByToken
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductOption
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Test fetching prepacks through search & other endpoints
 */
@TagProductArea(ProductArea.PREPACKS)
internal class PrePackFetchingTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .extraModules(TestCoreWireCacheModule)
        .addOverrideModules(
            BackendExclusivityAgreementModule,
            BackendProductPageModule,
        )
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        retailerUser = retailerUserTesterFactory.signUp()
    }

    @Test
    fun `get & post product fetch prepacks`() {
        val (product, collection) = prePackProductBuilderProvider.get()
            .setPackName("Tasseled Cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildReplicated(brandUser.getBrandToken(), serviceEventFixture)

        with(retailerUser.getRetailerPdpResponseByToken(product.token!!).product!!.options.values.single()) {
            assertThat(type).isEqualTo(ProductOption.Type.PRE_PACK)
            assertThat(token).isEqualTo(collection.token)
        }
    }
}
