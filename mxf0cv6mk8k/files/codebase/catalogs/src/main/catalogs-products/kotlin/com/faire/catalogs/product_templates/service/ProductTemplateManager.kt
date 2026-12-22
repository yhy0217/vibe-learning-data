package com.faire.catalogs.product_templates.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.catalogs.persistence.entities.DbCatalogProductTemplate
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.product_templates.persistence.queries.CatalogsProductTemplateQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductTemplate
import com.faire.proto.data.TemplateField
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTemplateManager @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productFetcher: CatalogProductFetcher,
    private val dbProductTemplateFactory: DbCatalogProductTemplate.Factory,
) {
    fun createFromProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        name: String,
        includedFields: List<TemplateField>,
    ): ProductTemplate {
        validateName(name)
        ProductTemplateFieldValidator.validate(includedFields)

        return transactor.callPrimary { session ->
            val existingProduct = productFetcher.findByTokenForBrand(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                includeDeleted = false,
            ) ?: throw notFound(productToken)

            requireUniqueName(session, brandToken, name, excludingToken = null)

            val product = wireAdapter.toWire(existingProduct).toBrandProductUpdate()
            val data = ProductTemplateDataExtractor.extract(product, includedFields)

            val dbProductTemplate = dbProductTemplateFactory.create(
                session = session,
                name = name,
                brandToken = brandToken,
                data = data,
            )

            wireAdapter.toWire(dbProductTemplate)
        }
    }

    fun update(
        brandToken: Token<BRAND>,
        token: Token<PRODUCT_TEMPLATE>,
        name: String?,
        includedFields: List<TemplateField>?,
    ): ProductTemplate {
        return transactor.callPrimary { session ->
            val dbProductTemplate = getForBrand(session, brandToken, token)

            if (name != null) {
                validateName(name)
                requireUniqueName(session, brandToken, name, excludingToken = token)
                dbProductTemplate.rename(name)
            }

            if (includedFields != null) {
                ProductTemplateFieldValidator.validate(includedFields)
                requireRequest(dbProductTemplate.data.includedFields.containsAll(includedFields)) {
                    "Cannot add a field the template has no data for; recreate the template to include new fields"
                }
                dbProductTemplate.updateData(
                    includedFields = includedFields,
                    newData = ProductTemplateDataExtractor.applyFieldMask(dbProductTemplate.data, includedFields),
                )
            }

            session.update(dbProductTemplate)
            wireAdapter.toWire(dbProductTemplate)
        }
    }

    fun delete(brandToken: Token<BRAND>, token: Token<PRODUCT_TEMPLATE>) {
        transactor.callPrimary { session ->
            val dbProductTemplate = getForBrand(session, brandToken, token)
            dbProductTemplate.delete()
            session.update(dbProductTemplate)
        }
    }

    fun listForBrand(brandToken: Token<BRAND>): List<ProductTemplate> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsProductTemplateQueries.findByBrand(session, brandToken).map { wireAdapter.toWire(it) }
        }
    }

    private fun getForBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        token: Token<PRODUCT_TEMPLATE>,
    ): DbCatalogProductTemplate {
        val dbProductTemplate = CatalogsProductTemplateQueries.findByToken(session, token)
        if (dbProductTemplate.brandToken != brandToken || dbProductTemplate.deleted) {
            throw notFound(token)
        }
        return dbProductTemplate
    }

    private fun requireUniqueName(
        session: WriteSession,
        brandToken: Token<BRAND>,
        name: String,
        excludingToken: Token<PRODUCT_TEMPLATE>?,
    ) {
        val existing = CatalogsProductTemplateQueries.singleOrNullByNameLower(session, brandToken, name.lowercase())
        requireRequest(existing == null || existing.token == excludingToken) {
            "A template named '$name' already exists"
        }
    }

    private fun validateName(name: String) {
        requireRequestNotNullOrBlank(name) { "Template name must not be blank" }
        requireRequest(name.length <= MAX_PRODUCT_TEMPLATE_NAME_LENGTH) {
            "Template name must be less than or equal to $MAX_PRODUCT_TEMPLATE_NAME_LENGTH characters"
        }
    }

    companion object {
        const val MAX_PRODUCT_TEMPLATE_NAME_LENGTH = 255
    }
}
