package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ConvertResult
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductConverter
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvRowGroupPreparer
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.common.TokenType.BRAND
import com.faire.common.toList
import com.faire.common.toToken
import com.faire.core.protos.toBrandProductUpdate
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.csv.rows.Row
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ApparelAttributeSlugs
import com.faire.product.ApparelAttributes
import com.faire.product.ProductLifecycleStateSanitizer.sanitizeInputProductState
import com.faire.product.ProductVariationHelper
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductUpdate
import com.faire.taxonomy.BaseTaxonomyLoader
import com.opencsv.CSVReader
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import java.io.StringReader

internal class ProductCsvConversionFixture(
    taxonomyTypes: Set<String> = setOf(),
    private val apparelAttributeValues: List<ProductTaxonomyAttributeValues> = listOf(),
    oldProduct: Product? = null,
    productLookupIsStubbed: Boolean = oldProduct != null,
) {
    private val brandToken = BRAND_TOKEN.toToken<BRAND>()

    private val taxonomyLoader = mockk<BaseTaxonomyLoader>()
    private val transactor = mockk<Transactor>()
    private val productVariationHelper = mockk<ProductVariationHelper>()

    private val productConverter = ProductConverter(
        transactor = transactor,
        wireAdapter = mockk(),
        productVariationHelper = productVariationHelper,
        taxonomyLoader = taxonomyLoader,
        productOptionSorter = ProductOptionSorter(),
    )

    init {
        every {
            taxonomyLoader.getFullyQualifiedTaxonomyTypeOrNull(any(), LocaleKey.ENGLISH)
        } answers {
            val requestedName = firstArg<TaxonomyType>().name
            if (requestedName in taxonomyTypes) TaxonomyType(name = requestedName) else null
        }
        if (productLookupIsStubbed) {
            every { transactor.callPrimaryReadOnly<Product?>(any(), any()) } returns oldProduct
            every { productVariationHelper.patchProductVariationMapEntryImages(any(), any()) } answers {
                callOriginal()
            }
            every { productVariationHelper.fillInEntryValues(any()) } answers { callOriginal() }
        }
    }

    fun convert(csv: String): List<BrandProductUpdate> {
        val prepared = prepare(csv)
        assertThat(prepared.unmappedColumnErrors).isEmpty()
        val groups = when (val result = prepared.rowGroups) {
            is CsvResult.Success -> result.value
            is CsvResult.Failure -> error("csv failed to prepare: ${result.error}")
        }

        return groups.map { group ->
            when (val result = productConverter.convert(group, brandToken, apparelAttributeValues)) {
                is ConvertResult.Success -> sanitizeInputProductState(result.product).toBrandProductUpdate()
                is ConvertResult.Failure -> error("row ${group.productRow.number} failed to convert: ${result.error}")
            }
        }
    }

    fun convertReportingErrors(csv: String): ConversionOutcome {
        val prepared = prepare(csv)
        val groups = when (val result = prepared.rowGroups) {
            is CsvResult.Success -> result.value
            is CsvResult.Failure -> error("csv failed to prepare: ${result.error}")
        }

        val products = mutableListOf<BrandProductUpdate>()
        val errors = mutableListOf<ProductCsvError>()
        for (group in groups) {
            when (val result = productConverter.convert(group, brandToken, apparelAttributeValues)) {
                is ConvertResult.Success -> products.add(
                    sanitizeInputProductState(result.product).toBrandProductUpdate(),
                )
                is ConvertResult.Failure -> errors.add(result.error)
            }
        }

        return ConversionOutcome(
            products = products.toList(),
            errors = prepared.unmappedColumnErrors + errors,
        )
    }

    fun prepare(csv: String): ProductCsvRowGroupPreparer.PreparedRowGroups =
        ProductCsvRowGroupPreparer.prepare(readNonBlankRows(csv))

    private fun readNonBlankRows(csv: String): List<Row> = CSVReader(StringReader(csv)).use { csvReader ->
        NonEmptyRowSequence(csvReader.iterator()).toList()
    }

    internal companion object {
        const val BRAND_TOKEN = "b_bulkuploadbrand"

        fun apparelAttributeValues(): List<ProductTaxonomyAttributeValues> = listOf(
            attributeValues(
                slug = ApparelAttributeSlugs.CARE_INSTRUCTIONS.id,
                name = ApparelAttributes.CARE_INSTRUCTIONS,
                values = ApparelAttributes.CARE_INSTRUCTIONS_ENTRIES,
            ),
            attributeValues(
                slug = ApparelAttributeSlugs.SEASON.id,
                name = ApparelAttributes.SEASON,
                values = ApparelAttributes.SEASON_ENTRIES,
            ),
        )

        private fun attributeValues(
            slug: String,
            name: String,
            values: List<String>,
        ): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = slug, name = name),
            values = values.map { value -> ProductTaxonomyAttributeValue(value_ = value) },
        )
    }

    internal data class ConversionOutcome(
        val products: List<BrandProductUpdate>,
        val errors: List<ProductCsvError>,
    )
}
