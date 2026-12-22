package com.faire.shipping.documents

import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.users.BrandUserTester
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetShippingDocumentsActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var shippingDocumentTestUtils: ShippingDocumentTestUtils

    @Test
    @RunJobs
    fun `documents endpoint returns the uploaded documents of a brand order`() {
        val brandUserTester = brandUserTesterFactory.create()
        val brandOrderToken = createBrandOrder(brandUserTester.getBrandToken())
        brandUserTester.setUpSession()
        shippingDocumentTestUtils.uploadSingleDocument(brandOrderToken)

        val response = shippingDocumentTestUtils.getShipmentDocuments(brandOrderToken)

        assertThat(response.documents).hasSize(1)
        with(response.documents.single()) {
            assertThat(token).isNotNull()
            assertThat(type).isEqualTo(ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN)
        }
    }

    @Test
    fun `documents endpoint returns no documents when the brand order has no document batch`() {
        val brandUserTester = brandUserTesterFactory.create()
        val brandOrderToken = createBrandOrder(brandUserTester.getBrandToken())
        brandUserTester.setUpSession()

        val response = shippingDocumentTestUtils.getShipmentDocuments(brandOrderToken)

        assertThat(response.documents).isEmpty()
    }

    @Test
    @RunJobs
    fun `documents endpoint does not return documents of a brand order owned by another brand`() {
        val ownerBrandUserTester = brandUserTesterFactory.create()
        val brandOrderToken = createBrandOrder(ownerBrandUserTester.getBrandToken())
        ownerBrandUserTester.setUpSession()
        shippingDocumentTestUtils.uploadSingleDocument(brandOrderToken)

        brandUserTesterFactory.create().setUpSession()

        assertThatThrownBy {
            shippingDocumentTestUtils.getShipmentDocuments(brandOrderToken)
        }.isForbidden()
    }

    private fun createBrandOrder(brandToken: Token<BRAND>): Token<BRAND_ORDER> {
        return shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = brandToken,
        )
    }
}
