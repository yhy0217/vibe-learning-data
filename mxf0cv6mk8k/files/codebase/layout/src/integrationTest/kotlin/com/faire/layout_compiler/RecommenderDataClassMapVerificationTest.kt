package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.TestLayoutAppModule
import com.faire.reflect.reflections.reflectFaireSubTypesOf
import com.google.inject.Injector
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

/**
 * Verifies that every concrete ComponentRecommender on the classpath has a corresponding entry in
 * the RecommenderData data-class MapBinder. Uses reflection to discover recommender classes
 * automatically, so new recommenders cannot be added without a matching map entry.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataClassMapVerificationTest {
    @MiskTestModule
    private val module = TestModule()
    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            install(TestComponentRecommenderModule)
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var injector: Injector

    @Inject
    private lateinit var dataClassMap: Map<String, @JvmSuppressWildcards KClass<@JvmSuppressWildcards RecommenderData>>

    @Test
    fun `all recommenders have correct entries in the data class map`() {
        val concreteRecommenderClasses = reflectFaireSubTypesOf<ComponentRecommender<*, *>>()
            .filterNot { it.kotlin.isAbstract }
            .filter { isProductionClass(it) }

        val errors = mutableListOf<String>()

        for (clazz in concreteRecommenderClasses) {
            val recommender = try {
                injector.getInstance(clazz)
            } catch (e: Exception) {
                // Skip classes not bound in this injector (e.g., monolith-only recommenders)
                continue
            }

            val recommenderClassName = recommender.getRecommenderClassName()
            val expectedDataClass = recommender.getRecommenderDataClass()
            val actualDataClass = dataClassMap[recommenderClassName]

            if (actualDataClass == null) {
                errors.add(
                    "Missing map entry for recommenderClassName='$recommenderClassName' " +
                        "(class: ${clazz.simpleName})",
                )
            } else if (actualDataClass != expectedDataClass) {
                errors.add(
                    "Wrong data class for '$recommenderClassName': " +
                        "expected ${expectedDataClass.simpleName}, got ${actualDataClass.simpleName}",
                )
            }

            val simpleName = clazz.simpleName!!
            if (simpleName != recommenderClassName && dataClassMap[simpleName] == null) {
                errors.add(
                    "Missing map entry for simpleName='$simpleName' " +
                        "(recommenderClassName='$recommenderClassName')",
                )
            }
        }

        assertThat(errors)
            .withFailMessage { "RecommenderData data class map is incomplete:\n${errors.joinToString("\n")}" }
            .isEmpty()
    }
}

private val TEST_SOURCE_SET_PATHS = setOf("/test/", "/testFixtures/", "/integrationTest/", "/componentTest/")

/** Returns true if the class was compiled from a production source set (src/main). */
private fun isProductionClass(clazz: Class<*>): Boolean {
    val path = runCatching { clazz.protectionDomain?.codeSource?.location?.path }.getOrNull()
        ?: return true // If we can't determine the source, include it to be safe
    return TEST_SOURCE_SET_PATHS.none { it in path }
}
