package com.faire.catalogs.products.search

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.index.service.ProductIndex
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProductOption
import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_PRIMARIES_COUNT
import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_REPLICAS_COUNT
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.gson.JsonAssertions
import com.faire.search.elasticsearch.ElasticsearchClusterName.PRIMARY
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import com.google.gson.JsonObject
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@MiskTest(startService = true)
internal class ProductIndexTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var productIndex: ProductIndex

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_PRIMARIES_COUNT, 20)
        settingsMutator.writeSingleValue(CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_REPLICAS_COUNT, 4)
    }

    @Test
    fun `product index has settings`() {
        val jsonString = productIndex.getIndexJsonBuilder(RealEnv.create("production"), PRIMARY)
            .toJson()
        val jsonObject = gson.fromJson(jsonString, JsonObject::class.java)

        with(JsonAssertions.assertThat(jsonObject)) {
            hasNestedField("settings", "index")
            hasNestedField("settings", "index", "number_of_shards").asLong().isEqualTo(20L)
            hasNestedField("settings", "index", "number_of_replicas").asLong().isEqualTo(4L)
        }
    }

    @Test
    fun `product index does not have analyzers`() {
        val jsonString = productIndex.getIndexJsonBuilder(RealEnv.create("production"), PRIMARY)
            .toJson()
        val jsonObject = gson.fromJson(jsonString, JsonObject::class.java)

        with(JsonAssertions.assertThat(jsonObject)) {
            hasField("settings")
            doesNotHaveField("analysis")
        }
    }

    @Test
    fun `product index has mappings`() {
        val jsonString = productIndex.getIndexJsonBuilder(RealEnv.create("production"), PRIMARY)
            .toJson()
        val jsonObject = gson.fromJson(jsonString, JsonObject::class.java)

        JsonAssertions.assertThat(jsonObject).hasField("mappings")
    }

    @Test
    fun `product mapping only has mappings`() {
        val jsonString = productIndex.getIndexJsonBuilder(RealEnv.create("production"), PRIMARY).mappings.toJson()
        val jsonObject = gson.fromJson(jsonString, JsonObject::class.java)

        with(JsonAssertions.assertThat(jsonObject)) {
            hasField("dynamic")
            doesNotHaveField("number_of_shards")
            doesNotHaveField("number_of_replicas")
            doesNotHaveField("mappings")
            doesNotHaveField("settings")
        }
    }

    @Test
    fun `enforce all declared fields in IndexedProduct have proper json mappings`() {
        // any keywords that should be ignored should be added in the set
        val exceptedFields = setOf("Companion")
        val jsonString = productIndex.getIndexJsonBuilder(RealEnv.create("production"), PRIMARY)
            .toJson()
        val jsonObject = gson.fromJson(jsonString, JsonObject::class.java)

        val productDeclaredFields = IndexedProduct::class.java.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) }
        assertThat(productDeclaredFields).allSatisfy { field ->
            if (field.name !in exceptedFields) {
                JsonAssertions.assertThat(jsonObject).hasNestedField("mappings", "properties", field.name)
            }
        }

        val productOptionDeclaredFields = IndexedProductOption::class.java.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) }
        assertThat(productOptionDeclaredFields).allSatisfy { field ->
            if (field.name !in exceptedFields) {
                JsonAssertions.assertThat(jsonObject).hasNestedField("mappings", "properties", "options", "properties", field.name)
            }
        }
    }
}
