package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.brand.catalog.client.FakeInternalBrandCatalogUpdateRequisitionServiceApi
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoImportRunRequisitionValidator
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoImportRunRequisitionValidator.Companion.REQUISITION_NOT_FOUND_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoImportRunRequisitionValidator.Companion.REQUISITION_NOT_OPEN_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoImportRunRequisitionValidator.Companion.REQUISITION_NOT_UPDATE_EXISTING_PRODUCTS_MESSAGE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.State
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.State.PENDING_REVIEW
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.Type
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.Type.ADD_NEW_PRODUCTS
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.Type.UPDATE_EXISTING_PRODUCTS
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class WorkatoImportRunRequisitionValidatorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var validator: WorkatoImportRunRequisitionValidator

    @Inject
    private lateinit var internalBrandCatalogUpdateRequisitionServiceApi: FakeInternalBrandCatalogUpdateRequisitionServiceApi

    @ParameterizedTest
    @EnumSource(State::class, names = ["PENDING_REVIEW", "IN_PROGRESS"])
    fun `accepts open update existing products requisitions`(state: State) {
        val requisitionToken = addRequisition(state = state)

        assertThatCode { validator.requireLinkable(requisitionToken) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects unknown requisition`() {
        assertThatThrownBy {
            validator.requireLinkable(Token.generate())
        }.isBadRequest(REQUISITION_NOT_FOUND_MESSAGE)
    }

    @Test
    fun `rejects requisition of the wrong type`() {
        val requisitionToken = addRequisition(type = ADD_NEW_PRODUCTS)

        assertThatThrownBy {
            validator.requireLinkable(requisitionToken)
        }.isBadRequest(REQUISITION_NOT_UPDATE_EXISTING_PRODUCTS_MESSAGE)
    }

    @ParameterizedTest
    @EnumSource(State::class, names = ["STALLED", "CLOSED"])
    fun `rejects stalled and closed requisitions`(state: State) {
        val requisitionToken = addRequisition(state = state)

        assertThatThrownBy {
            validator.requireLinkable(requisitionToken)
        }.isBadRequest(REQUISITION_NOT_OPEN_MESSAGE)
    }

    @Test
    fun `rejects a requisition whose state is not reported`() {
        val requisitionToken = addRequisition(state = null)

        assertThatThrownBy {
            validator.requireLinkable(requisitionToken)
        }.isBadRequest(REQUISITION_NOT_OPEN_MESSAGE)
    }

    private fun addRequisition(
        type: Type = UPDATE_EXISTING_PRODUCTS,
        state: State? = PENDING_REVIEW,
    ): Token<BRAND_CATALOG_UPDATE_REQUISITION> {
        val requisitionToken = Token.generate<BRAND_CATALOG_UPDATE_REQUISITION>()
        internalBrandCatalogUpdateRequisitionServiceApi.addRequisition(
            requisitionToken = requisitionToken,
            brandToken = Token.generate(),
            type = type,
            state = state,
        )
        return requisitionToken
    }
}
