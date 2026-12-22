package com.faire.catalogs.product_change_history

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.service.hasProductChangeHistoryLoggedEntityFieldAnnotation
import com.faire.catalogs.product_change_history.service.isProductChangeHistoryLoggedEntity
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import kotlin.reflect.full.memberProperties

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@MiskTest(startService = true)
internal class ProductChangeHistoryFieldJsonSerializationTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(TestProductChangeHistoryEntitiesModule)
        }
    }

    @Inject
    private lateinit var dbEntities: Set<Class<out DbEntity>>

    @Inject
    private lateinit var gson: Gson

    private lateinit var productChangeHistoryDbEntities: Set<Class<out DbEntity>>

    @BeforeEach
    fun setUp() {
        productChangeHistoryDbEntities = dbEntities.filter { it.isProductChangeHistoryLoggedEntity() }.toSet()
    }

    @Test
    fun `every annotated field type must be mapped in the test cases`() {
        val annotatedFieldTypes = findAllAnnotatedFieldTypes()
        assertThat(TEST_CASES.keys).containsAll(annotatedFieldTypes)
    }

    @Test
    fun `every annotated field type must be serializable to JSON`() {
        assertThat(TEST_CASES).allSatisfy { typeKClass, exampleValue ->
            val serialized = gson.toJson(exampleValue)
            val deserialized = gson.fromJson(serialized, typeKClass.java)
            assertThat(deserialized).isEqualTo(exampleValue)
        }
    }

    private fun findAllAnnotatedFieldTypes(): Set<KClass<*>> {
        return productChangeHistoryDbEntities
            .asSequence()
            .flatMap(::findAnnotatedProperties)
            .mapToSet { it.returnType.classifier as KClass<*> }
    }

    private fun findAnnotatedProperties(javaClass: Class<*>): List<KProperty<*>> {
        return javaClass.kotlin.memberProperties.filter { property ->
            property.hasProductChangeHistoryLoggedEntityFieldAnnotation()
        }
    }

    companion object {
        val TEST_CASES = mapOf<KClass<*>, Any>(
            String::class to "Test string",
            Int::class to 1,
            Long::class to 1L,
            Double::class to 1.0,
            FaireMoney::class to moneyOf(100L, CurrencyUnit.USD),
            InventoryQuantity::class to InventoryQuantity.Quantity(100L),
        )
    }
}
