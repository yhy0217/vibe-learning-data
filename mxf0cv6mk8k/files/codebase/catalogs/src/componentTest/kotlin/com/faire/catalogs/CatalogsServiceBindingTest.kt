package com.faire.catalogs

import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.common.mapToSet
import com.faire.core.env.ContainerType
import com.faire.core.env.FakeAwsRegions
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.getInstance
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.DeploymentContext
import com.faire.misk.common.ServiceBindingBaseTest
import com.faire.reflect.reflections.reflectFaireSubTypesOf
import com.faire.tasks.TaskDefinitions
import com.google.inject.Guice
import com.squareup.wire.Service
import com.squareup.wire.WireRpc
import misk.config.MiskConfig
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import wisp.deployment.STAGING
import wisp.deployment.TESTING
import java.time.Duration
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsServiceBindingTest : ServiceBindingBaseTest(
    serviceModule = CatalogsModule(
        deploymentContext = DeploymentContext(
            deployment = TESTING,
            containerType = ContainerType.DEVELOPMENT,
            region = FakeAwsRegions.create(),
        ),
        config = MiskConfig.load(CATALOGS_APP_NAME, TESTING),
    ),
    serviceTestTimeout = Duration.ofSeconds(90),
    databaseType = DatabaseType.COCKROACHDB,
) {
    override val knownUnmappedDatabaseTableNames: Collection<String> = setOf(
        "test_localizable_entities",
        "test_localizable_entities_localized_data",
        "category_taxonomy_attributes",
        "job_tickets", // TODO(shawn): remove when enabled in prod
        "post_transaction_work", // Intentionally query-only for the durable-work hot path.
        // Created by catalogs migration v202604292052; entity mapping not yet added.
        "false_oos_product_option_exclusion",
        "inventory_operation_idempotency_keys",
    )
    override val knownToOneJoinOnNonPrimaryKeyBaseline = setOf(
        "com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfile#productTaxProfile",
        "com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion#suggestedImage",
        "com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion#currentImage",
    )
    override val knownLazyToOneIgnoringNotFoundBaseline = setOf(
        "com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation#brandProductTag",
        "com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation#product",
        "com.faire.catalogs.persistence.entities.DbCatalogProduct\$DbLocalizedData#product",
        "com.faire.catalogs.persistence.entities.DbCatalogProductCreationSource#product",
        "com.faire.catalogs.persistence.entities.DbCatalogProductCustomization#product",
        "com.faire.catalogs.persistence.entities.DbCatalogProductInformation#product",
        "com.faire.catalogs.persistence.entities.DbCatalogProductOptionCreationSource#productOption",
        "com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariation#productVariationMapEntry",
        "com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariation#productVariationMapEntryValue",
        "com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue#taxonomyAttributeValue",
        "com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue\$DbLocalizedData#productTaxonomyAttributeValue",
        "com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentPreferences#productOption",
        "com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy#productOption",
        "com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection#brandReference",
        "com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection\$DbLocalizedData#productCollection",
        "com.faire.catalogs.persistence.replicated.DbCatalogBrand#owner",
        "com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItem#importJob",
        "com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfile#productOption",
        "com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfile#productTaxProfile",
        "com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode#taxonomyType",
        "com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue#taxonomyAttribute",
        "com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue#taxonomyAttributeValue",
        "com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue#taxonomyType",
    )

    @Test
    fun `all service specific blocking servers are bound`() {
        val servicePackage = this::class.java.packageName

        val inPackageBlockingServers = reflectFaireSubTypesOf<Service>()
            .asSequence()
            .filter { it.packageName.contains(servicePackage) }
            .filter { serviceClass ->
                serviceClass.methods.any { method ->
                    method.getAnnotation<WireRpc>(WireRpc::class.java) != null
                }
            }
            .toSet()

        if (inPackageBlockingServers.isEmpty()) return

        val interfaceBoundOnActions = reflectFaireSubTypesOf<WebAction>()
            .asSequence()
            .filterNot { it.kotlin.isAbstract }
            .flatMap { it.interfaces.toSet() }
            .toSet()

        val unboundBlockingServers = (inPackageBlockingServers - interfaceBoundOnActions).mapToSet { it.simpleName }
        assertThat(unboundBlockingServers)
            .withFailMessage {
                "Blocking servers are not bound: $unboundBlockingServers"
            }
            .isEmpty()
    }

    @Test
    fun `web container injector builds with real cluster bindings and excludes canary task`() {
        val injector = Guice.createInjector(
            CatalogsModule(
                deploymentContext = DeploymentContext(
                    deployment = STAGING,
                    containerType = ContainerType.WEB_SERVER,
                    region = FakeAwsRegions.create(),
                ),
                config = MiskConfig.load(CATALOGS_APP_NAME, STAGING),
            ),
        )
        try {
            assertThat(injector.getInstance<TaskDefinitions>().taskNames)
                .doesNotContain("PtwKafkaCanaryTask")
        } finally {
            injector.getInstance<FaireExecutors>().close()
        }
    }

    @Test
    fun `worker container injector binds canary task`() {
        val injector = Guice.createInjector(
            CatalogsModule(
                deploymentContext = DeploymentContext(
                    deployment = STAGING,
                    containerType = ContainerType.WORKER,
                    region = FakeAwsRegions.create(),
                ),
                config = MiskConfig.load(CATALOGS_APP_NAME, STAGING),
            ),
        )
        try {
            assertThat(injector.getInstance<TaskDefinitions>().taskNames)
                .contains("PtwKafkaCanaryTask")
        } finally {
            injector.getInstance<FaireExecutors>().close()
        }
    }

    @Test
    @Disabled("FD-339322: Extremely flaky in CI; disabled to protect CI stability pending root-cause fix")
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    override fun `service starts and stops`() {
        super.`service starts and stops`()
    }
}
