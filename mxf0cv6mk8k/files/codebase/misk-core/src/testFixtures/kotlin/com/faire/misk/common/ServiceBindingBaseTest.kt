package com.faire.misk.common

import com.faire.common.RedactedString
import com.faire.common.mapToSet
import com.faire.common.test.ForTests
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.event.Event
import com.faire.core.event.EventConsumer
import com.faire.core.event.GerCerVersionedEntityEvent
import com.faire.core.event.PublishableEntity
import com.faire.core.event.StreamName
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.getInstance
import com.faire.core.inject.getInstanceWithAnnotation
import com.faire.core.jobqueue.DatabaseSourcedMqJob
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import com.faire.core.lifecycle.FaireLifecycleService
import com.faire.core.lifecycle.ForLifecycle
import com.faire.core.lifecycle.LifecyclePhases
import com.faire.core.localization.LocalizableStringFieldContract
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.NoSession
import com.faire.core.session.ShopifyAppProxyRequest
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.data.provider.RedisBackedDataProviderReloaderTask
import com.faire.misk.persistence.FaireMiskAppliedMigrationsModule.ListAppliedMigrationsAction
import com.faire.persistence.DatabaseSourcedJobsPreprocessor
import com.faire.persistence.DbEntity
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.TestSchemaDatabase
import com.faire.persistence.UnsafeTransactorModule
import com.faire.persistence.child_entity.ChildEntityParentTransactorBinding
import com.faire.persistence.contributeSchemaEntities
import com.faire.persistence.entityset.AllBoundEntitiesKey
import com.faire.persistence.getTableName
import com.faire.persistence.hasMigratingEntityReplicationListener
import com.faire.persistence.hibernate.HibernateNPlusOneJoinDetector
import com.faire.persistence.isReadOnlyView
import com.faire.persistence.isSharedTranslationsTable
import com.faire.persistence.migrations.CockroachDatabaseCreator
import com.faire.persistence.migrations.DatabaseCreator
import com.faire.persistence.migrations.DatabaseMigrator
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.persistence.schema_validators.CockroachDbSchemaValidatorModule
import com.faire.persistence.schema_validators.MySqlSchemaValidatorModule
import com.faire.persistence.schema_validators.NoUnmappedCockroachDbTables
import com.faire.persistence.schema_validators.NoUnmappedMySqlTables
import com.faire.persistence.schema_validators.NoUnmappedTableSuppression
import com.faire.reflect.reflections.reflectFaireSubTypesOf
import com.faire.settings.TestSettingsDynamoModule
import com.faire.tasks.TaskDefinitions
import com.faire.test.TestingConstants.SERVICE_STARTUP_TIME_SEC
import com.google.common.util.concurrent.Service
import com.google.common.util.concurrent.ServiceManager
import com.google.inject.ConfigurationException
import com.google.inject.Guice
import com.google.inject.Injector
import com.google.inject.Key
import com.google.inject.Module
import com.google.inject.Stage
import com.google.inject.TypeLiteral
import com.google.inject.name.Names
import com.google.inject.util.Modules
import jakarta.inject.Singleton
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.Authenticated
import misk.web.actions.WebAction
import misk.web.actions.WebActionEntry
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.SoftAssertions.assertSoftly
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.Timeout
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.sql.DriverManager
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeoutException

private const val MAX_DISPLAYED_WEB_ACTION_PATH_FAILURES = 250
private val databasePreparationLocks = ConcurrentHashMap<String, Any>()
private val createdDatabases = ConcurrentHashMap.newKeySet<String>()

private val logger = Logger.getLogger(ProductArea.TEST)

private val DEFAULT_SERVICE_TEST_TIMEOUT = Duration.ofSeconds(30)

/**
 * The only WebAction every service is exempt from binding. It ships with misk-core, so it is on every service's
 * classpath, but only `DatabaseServiceShellModule` installs it, so services without a database never bind it.
 *
 * This is a one-off: do not add more exemptions here. Bind the WebAction, or list it in the service's own
 * [ServiceBindingBaseTest.knownUnboundWebActionQualifiedNames].
 */
private val DATABASE_ONLY_WEB_ACTION_NAME = ListAppliedMigrationsAction::class.java.canonicalName

/**
 * Provides a base test class for verifying a service starts.
 */
@TagProductArea(ProductArea.WEBSERVER)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class ServiceBindingBaseTest protected constructor(
    private val serviceModule: Module,
    private val databaseType: DatabaseType,
    private val additionalModules: Set<Module> = setOf(
        // Setting up settings is non-trivial and not worthwhile for this test.
        TestSettingsDynamoModule(),
    ),
    private val allowSlowStopAfterPeriod: Boolean = false,
    private val additionalServiceVerifications: (Injector) -> Unit = { },
    private val serviceTestTimeout: Duration = DEFAULT_SERVICE_TEST_TIMEOUT,
    private val unboundLifecycleServices: Collection<String> = setOf(),
    /**
     * Whether [verifyStartUpAndShutdown] (used by the `service starts and stops` test) should
     * construct its injector with [Stage.PRODUCTION] to match how the Misk app runs in real prod
     * once `MISK_GUICE_STAGE=PRODUCTION` is rolled out.
     *
     * Default is `true`. Subclasses should only override this to `false` as a short-term workaround
     * for a known eager-singleton gap in production wiring that test fakes don't override (e.g. a
     * `@Provides` that calls `Retrofit.Builder.baseUrl(configVars.getString(...))` against an empty
     * URL). The underlying gap should be fixed and the override removed before
     * `MISK_GUICE_STAGE=PRODUCTION` is enabled in deploy config for the affected service.
     */
    private val useProductionStageForStartupTest: Boolean = true,
) {
    protected open val knownUnboundWebActionQualifiedNames: Set<String> = setOf()
    protected open val knownUnmappedDatabaseTableNames: Collection<String> = setOf()
    protected open val knownToOneJoinOnNonPrimaryKeyBaseline: Set<String> = setOf()

    /**
     * Known `LAZY` to-one fields carrying `@NotFound(action = NotFoundAction.IGNORE)`, which Hibernate loads eagerly.
     * `null`, the default, skips the check; services opt in by overriding this with their baseline.
     */
    protected open val knownLazyToOneIgnoringNotFoundBaseline: Set<String>? = null

    /**
     * Provides a quick mechanism for specifying the database type started by default.
     */
    enum class DatabaseType {
        MYSQL,
        COCKROACHDB,
        NONE,
    }

    protected fun verifyStartUpAndShutdown(
        serviceModule: Module,
        serviceTestTimeout: Duration = DEFAULT_SERVICE_TEST_TIMEOUT,
        additionalVerifications: (Injector) -> Unit = {},
    ) {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val startStopFuture = executor.submit {
                // Use Stage.PRODUCTION here to match how Misk apps run in prod after
                // MISK_GUICE_STAGE=PRODUCTION is rolled out, so eager-singleton failures
                // surface in CI rather than at pod startup. The other test methods in
                // this base class deliberately stay on the Guice DEVELOPMENT default —
                // each one constructs a fresh injector via [withInjector], and forcing
                // PRODUCTION on all of them would eagerly allocate a Hibernate
                // SessionFactory per test method, exhausting MySQL connections under
                // parallel CI runs.
                val injector = if (useProductionStageForStartupTest) {
                    Guice.createInjector(
                        Stage.PRODUCTION,
                        additionalModules + serviceModule,
                    )
                } else {
                    Guice.createInjector(additionalModules + serviceModule)
                }

                try {
                    additionalVerifications(injector)
                    prepareDatabaseForStartup(injector)

                    val serviceManager = injector.getInstance<ServiceManager>()

                    assertThatCode {
                        serviceManager.startAsync()
                        val startUpTimeout = serviceTestTimeout.multipliedBy(3).dividedBy(4)
                        serviceManager.awaitHealthy(startUpTimeout)
                    }.doesNotThrowAnyException()

                    assertThatCode {
                        serviceManager.stopAsync()
                        val shutdownTimeout = serviceTestTimeout.multipliedBy(1).dividedBy(4)
                        serviceManager.awaitStopped(shutdownTimeout)
                    }.doesNotThrowAnyException()
                } finally {
                    closeAutoCloseables(injector)
                }
            }

            assertThatCode {
                try {
                    // Upper bound on how long we'll wait.
                    startStopFuture.get(serviceTestTimeout.toMillis(), MILLISECONDS)
                } catch (te: TimeoutException) {
                    logger.warn(te, "Failed to run service start/stop within ${SERVICE_STARTUP_TIME_SEC}s")
                    if (!allowSlowStopAfterPeriod) {
                        throw te
                    }
                }
            }.doesNotThrowAnyException()
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    open fun `all WebActions are bound in guice`() {
        // Misk replaces the $ separator for nested classes for WebActionEntry#qualifiedName
        val definedWebActions = reflectFaireSubTypesOf<WebAction>()
            .filterNot { it.kotlin.isAbstract }
            .filterNot { webAction ->
                // TODO: Create separate annotation for test WebActions to avoid misattributing
                //       test fake ownership to the Productivity team.
                webAction.annotations.any { annotation ->
                    (annotation as? TagProductArea)?.area == ProductArea.TEST
                }
            }
            .mapToSet { it.name.replace("\$", ".") }
        withInjector { injector ->
            val boundFaireWebActions = injector.getInstance<Set<WebActionEntry>>()
                // Misk binds a few WebActions that we can ignore
                .filter { it.actionClass.qualifiedName?.startsWith("com.faire.") == true }
                .mapToSet { it.actionClass.qualifiedName }

            val unboundWebActions = definedWebActions
                .minus(boundFaireWebActions)
                .minus(knownUnboundWebActionQualifiedNames + DATABASE_ONLY_WEB_ACTION_NAME)
            assertThat(unboundWebActions)
                .describedAs("Ensure that all WebActions are bound in guice")
                .isEmpty()

            assertThat(knownUnboundWebActionQualifiedNames - boundFaireWebActions - definedWebActions)
                .describedAs("No extra entries allowed in knownUnboundWebActionQualifiedNames")
                .isEmpty()
        }
    }

    @Test
    open fun `all WebAction HTTP paths are unique by method`() {
        withInjector { injector ->
            val boundEntries = injector.getInstance<Set<WebActionEntry>>()
                .filter { it.actionClass.qualifiedName?.startsWith("com.faire.") == true }
            val failures = WebActionPathConflictDetector.detectConflicts(boundEntries)
            val displayedFailures = failures.sorted().take(MAX_DISPLAYED_WEB_ACTION_PATH_FAILURES)
            assertThat(failures).withFailMessage {
                "Found ${failures.size} WebAction path conflict(s). Showing ${displayedFailures.size}:\n" +
                    displayedFailures.joinToString(separator = "\n")
            }.isEmpty()
        }
    }

    @Test
    open fun `@ShopifyAppProxyRequest usage requires ShopifyAppProxyAuthModule`() {
        // 1) Find all WebAction methods annotated with @ShopifyAppProxyRequest
        val annotatedEndpoints = reflectFaireSubTypesOf<WebAction>()
            .filterNot { it.kotlin.isAbstract }
            .filter { action ->
                action.methods.any { it.isAnnotationPresent(ShopifyAppProxyRequest::class.java) }
            }

        // No usages in this service? Nothing to enforce.
        if (annotatedEndpoints.isEmpty()) return

        withInjector { injector ->
            val accessAnnotations = try {
                injector.getInstance<Set<AccessAnnotationEntry>>().mapToSet { it.annotation }
            } catch (_: ConfigurationException) {
                setOf()
            }
            assertThat(accessAnnotations)
                .withFailMessage(
                    "Found endpoints annotated with @ShopifyAppProxyRequest but the service " +
                        "has not installed ShopifyAppProxyAuthModule",
                )
                .contains(ShopifyAppProxyRequest::class)
        }
    }

    @Test
    open fun `@NoSession is not combined with other access annotations`() {
        val noSessionEndpoints = reflectFaireSubTypesOf<WebAction>()
            .filterNot { it.kotlin.isAbstract }
            .flatMap { action -> action.methods.filter { it.isAnnotationPresent(NoSession::class.java) } }

        // No usages in this service? Nothing to enforce.
        if (noSessionEndpoints.isEmpty()) return

        withInjector { injector ->
            val otherAccessAnnotations = try {
                injector.getInstance<Set<AccessAnnotationEntry>>().mapToSet { it.annotation }
            } catch (_: ConfigurationException) {
                setOf()
            }.minus(NoSession::class).plus(Authenticated::class)

            // @Authenticated is handled by Misk directly rather than registered as an AccessAnnotationEntry.
            // Misk grants access when any annotation on an action allows it, and @NoSession allows any caller,
            // so combining it with another access annotation silently removes that annotation's restriction.
            val conflictingEndpoints = noSessionEndpoints
                .asSequence()
                .filter { method -> otherAccessAnnotations.any { method.isAnnotationPresent(it.java) } }
                .map { "${it.declaringClass.name}.${it.name}" }
                .sorted()
                .toList()
            assertThat(conflictingEndpoints)
                .describedAs("@NoSession allows any caller and must not be combined with other access annotations")
                .isEmpty()
        }
    }

    @Test
    open fun `@LocalizableStringIdField source properties have canonical toString`() {
        withInjector { injector ->
            val entities = try {
                injector.getInstance<MutableSet<Class<out DbEntity>>>()
            } catch (_: ConfigurationException) {
                return@withInjector
            }
            LocalizableStringFieldContract.assertContract(entities)
        }
    }

    @Test
    open fun `all PublishableEntity classes have their event publishing bound in a module`() {
        withInjector { injector ->
            val boundEventNames = injector.getInstance<MutableMap<Class<out Event>, StreamName>>()
                .map { it.key.typeName }
            val eventNamesFromPublishableEntities = injector.getInstance<MutableSet<Class<out DbEntity>>>()
                .mapNotNull { dbClass ->
                    dbClass.genericInterfaces.asSequence().filterIsInstance<ParameterizedType>()
                        .singleOrNull { it.rawType == PublishableEntity::class.java }
                        ?.actualTypeArguments
                        ?.map { it.typeName }
                        ?.singleOrNull()
                }
            val unboundEvents = eventNamesFromPublishableEntities - boundEventNames
            assertThat(unboundEvents)
                .withFailMessage {
                    "The following events are declared on PublishableEntity but are not bound with PublishableEntityModule: $unboundEvents"
                }.isEmpty()
        }
    }

    @Test
    open fun `all CerGerPublishableEntity classes are MigratingEntity and have event publishing bound`() {
        withInjector { injector ->
            val boundEventNames = injector.getInstance<MutableMap<Class<out Event>, StreamName>>()
                .map { it.key.typeName }
            val entities = injector.getInstance<MutableSet<Class<out DbEntity>>>()
            val cerGerEntities = entities.filter { CerGerPublishableEntity::class.java.isAssignableFrom(it) }

            val nonMigrating = cerGerEntities.filter {
                !ServiceMigrationConfiguration.MigratingEntity::class.java.isAssignableFrom(it)
            }
            assertThat(nonMigrating)
                .withFailMessage {
                    "CerGerPublishableEntity classes must implement ServiceMigrationConfiguration.MigratingEntity: " +
                        nonMigrating.map { it.name }
                }
                .isEmpty()

            val eventTypesFromCerGerEntities = cerGerEntities.mapNotNull { dbClass ->
                dbClass.genericInterfaces.asSequence().filterIsInstance<ParameterizedType>()
                    .singleOrNull { it.rawType == CerGerPublishableEntity::class.java }
                    ?.actualTypeArguments
                    ?.singleOrNull()
            }

            val nonGerCerEvents = eventTypesFromCerGerEntities
                .filterNot { it is Class<*> && GerCerVersionedEntityEvent::class.java.isAssignableFrom(it) }
                .map { it.typeName }
            assertThat(nonGerCerEvents)
                .withFailMessage {
                    "The following events are declared on CerGerPublishableEntity but do not implement " +
                        "GerCerVersionedEntityEvent: $nonGerCerEvents"
                }
                .isEmpty()

            val unboundEvents = eventTypesFromCerGerEntities.map { it.typeName } - boundEventNames
            assertThat(unboundEvents)
                .withFailMessage {
                    "The following events are declared on CerGerPublishableEntity but are not bound with " +
                        "CerGerPublishableEntityModule: $unboundEvents"
                }
                .isEmpty()

            if (cerGerEntities.isNotEmpty()) {
                assertThat(injector.hasMigratingEntityReplicationListener())
                    .withFailMessage {
                        "CerGerPublishableEntity classes require GerReplicationListenerModule " +
                            "(install gerMigrationConfigurationInstallModule or GerReplicationListenerModule): " +
                            cerGerEntities.map { it.name }
                    }
                    .isTrue()
            }
        }
    }

    @OptIn(PersistenceInternal::class)
    @Test
    open fun `CerGerPublishableEntity classes are registered on every transactor bound for a database type`() {
        withInjector { injector ->
            val multiTransactorUtil = try {
                injector.getInstance<MultiTransactorUtil>()
            } catch (_: ConfigurationException) {
                return@withInjector
            }
            val cerGerEntitiesByDatabaseType = multiTransactorUtil.getAllTransactors()
                .mapValues { (_, transactor) ->
                    CerGerTransactorRegistrationDetector.cerGerEntities(
                        transactor.entitySet().entities(AllBoundEntitiesKey),
                    )
                }
            val missingRegistrations = CerGerTransactorRegistrationDetector.detectMissingRegistrations(
                cerGerEntitiesByDatabaseType,
            )

            assertThat(missingRegistrations)
                .withFailMessage {
                    "EntityChangedEventJobHandler resolves the transactor from the job's source database and skips " +
                        "tables that transactor does not know, dropping the CER event. Register each " +
                        "CerGerPublishableEntity on every transactor bound for a database type:\n" +
                        missingRegistrations.joinToString("\n")
                }
                .isEmpty()
        }
    }

    @Test
    open fun `PublishableEntity classes only on a custom transactor are owned by it`() {
        withInjector { injector ->
            PublishableEntityOwnershipDetector.assertNoMissingOwnership(injector)
        }
    }

    // Checks that bindings are satisfied by starting the service.
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    open fun `service starts and stops`() {
        verifyStartUpAndShutdown(serviceModule, serviceTestTimeout) { injector ->
            additionalServiceVerifications(injector)
        }
    }

    /**
     * Asserts that all associated [FaireLifecycleService]s are installed using one of the following modules:
     *  - [com.faire.core.lifecycle.InitializingServiceModule]
     *  - [com.faire.core.lifecycle.StartingServiceModule]
     *  - [com.faire.core.lifecycle.RunningServiceModule]
     *
     * Also asserts they are annotated with [Singleton].
     */
    @Test
    open fun `all lifecycle services are singletons and bound`() {
        withInjector { injector ->
            val boundServices = injector
                .getInstanceWithAnnotation<MutableMap<LifecyclePhases, MutableSet<Service>>>(ForLifecycle::class.java)
                .values
                .asSequence()
                .flatten()
                .mapToSet { it.javaClass } as Set<Class<out Service>>
            val services = injector.allBindings
                .asSequence()
                .map { it.key.typeLiteral.rawType }
                .filter { clazz ->
                    !Modifier.isAbstract(clazz.modifiers)
                        && !Modifier.isInterface(clazz.modifiers)
                        && clazz.name !in unboundLifecycleServices
                        && FaireLifecycleService::class.java.isAssignableFrom(clazz)
                }
                .toSet() as Set<Class<out FaireLifecycleService>>

            // soft asserts to report all failures
            assertThat(services).allSatisfy { service ->
                assertSoftly { softly ->
                    softly.assertThat(service).hasAnnotation(Singleton::class.java)
                    softly.assertThat(boundServices).contains(service)
                }
            }
        }
    }

    @Test
    open fun `all event consumers are singletons`() {
        val eventConsumers = reflectFaireSubTypesOf<EventConsumer<*>>()
            .filterNot { it.kotlin.isAbstract }

        // soft asserts to report all failures
        assertThat(eventConsumers).allSatisfy { eventConsumer ->
            assertSoftly { softly ->
                softly.assertThat(eventConsumer).hasAnnotation(Singleton::class.java)
            }
        }
    }

    @Test
    open fun `preprocessors for DatabaseSourcedMqJob extend DatabaseSourcedJobsPreprocessor`() {
        val offenders = reflectFaireSubTypesOf<JobsPendingPublishPreprocessor<*>>()
            .filterNot { it.kotlin.isAbstract }
            .filterNot { DatabaseSourcedJobsPreprocessor::class.java.isAssignableFrom(it) }
            .filter { preprocessesDatabaseSourcedJob(it) }
            .map { it.name }

        assertThat(offenders)
            .withFailMessage {
                "JobsPendingPublishPreprocessor implementations whose job is a DatabaseSourcedMqJob must extend " +
                    "DatabaseSourcedJobsPreprocessor so jobs from different databases are never merged: $offenders"
            }
            .isEmpty()
    }

    @Test
    open fun `RedisBackedDataProviderLoaderModule is installed if there are RedisBackedDataProviders`() {
        withInjector { injector ->
            val dataProviders = try {
                injector.getInstance<Set<RedisBackedDataProvider<*, *>>>()
            } catch (_: ConfigurationException) {
                setOf()
            }
            if (dataProviders.isEmpty()) {
                return@withInjector
            }

            // If there are any RedisBackedDataProviders bound, we have to install the tasks that reload them.
            assertThat(injector.getInstance<TaskDefinitions>())
                .withFailMessage(
                    "Missing RedisBackedDataProviderLoaderModule for ${dataProviders.map { it::class.simpleName }}",
                )
                .satisfies { tasks ->
                    assertThat(tasks[RedisBackedDataProviderReloaderTask::class]).isNotNull()
                }
        }
    }

    @Test
    open fun `no unmapped database tables`() {
        assumeTrue(databaseType != DatabaseType.NONE)
        withInjector(
            UnsafeTransactorModule,
            object : KAbstractModule() {
                override fun configure() {
                    // Schema validators (NoAutoIncrementColumns, NoUnmappedDatabaseTables,
                    // NoVarBinaryColumns and the CRDB equivalents) inject SchemaEntities, which is
                    // normally contributed by TestMySqlModule / TestCockroachDbModule. This test
                    // installs the schema validator modules directly against the production
                    // serviceModule, so contribute here from the unqualified entity multibinder
                    // the serviceModule already provides.
                    when (databaseType) {
                        DatabaseType.MYSQL -> {
                            install(MySqlSchemaValidatorModule)
                            binder().contributeSchemaEntities(TestSchemaDatabase.MYSQL_DATABASE)
                        }
                        DatabaseType.COCKROACHDB -> {
                            install(CockroachDbSchemaValidatorModule)
                            binder().contributeSchemaEntities(TestSchemaDatabase.COCKROACH_DATABASE)
                        }
                        DatabaseType.NONE -> TODO()
                    }
                    bindSet<NoUnmappedTableSuppression> {
                        for (tableName in knownUnmappedDatabaseTableNames) {
                            toInstance(NoUnmappedTableSuppression(tableName))
                        }
                    }
                }
            },
        ) { injector ->
            prepareDatabaseForSchemaValidation(injector)
            when (databaseType) {
                DatabaseType.MYSQL -> injector.getInstance<NoUnmappedMySqlTables>().run()
                DatabaseType.COCKROACHDB -> injector.getInstance<NoUnmappedCockroachDbTables>().run()
                DatabaseType.NONE -> TODO()
            }
        }
    }

    @OptIn(PersistenceInternal::class)
    @Test
    open fun `ChildEntity parents are registered on the same transactors`() {
        // Parent bumping uses the child's write session and cannot open another transactor.
        withInjector { injector ->
            val multiTransactorUtil = try {
                injector.getInstance<MultiTransactorUtil>()
            } catch (_: ConfigurationException) {
                return@withInjector
            }
            ChildEntityParentTransactorBinding.assertChildEntitiesShareTransactorsWithParents(
                multiTransactorUtil.getAllTransactors(),
            )
        }
    }

    @Test
    open fun `at most one mutable entity is bound per database table`() {
        val entities = withInjector { injector ->
            try {
                injector.getInstance<MutableSet<Class<out DbEntity>>>()
            } catch (_: ConfigurationException) {
                setOf()
            }
        }.map { it.kotlin }

        val tablesWithMultipleMutableEntities = entities
            .filterNot { it.isReadOnlyView() }
            .filterNot { it.isSharedTranslationsTable() }
            .groupBy { checkNotNull(it.getTableName()) { "$it is missing @Table" } }
            .filterValues { it.size > 1 }

        assertThat(tablesWithMultipleMutableEntities).isEmpty()
    }

    @Test
    open fun `all _ToOne joins should be by primary key`() {
        // Inspect only the entities bound by this service's module rather than every `@Entity` on
        // the test classpath. Previously the detector reflected over the whole classpath, which
        // forced services to baseline n + 1 violations on entities they don't own (and forced
        // services like `brands` to drag `backend-monolith` onto their componentTest classpath
        // just to keep the baseline consistent). Each service should only assert n + 1 hygiene on
        // entities its production module actually binds.
        val entities = withInjector { injector ->
            injector.getInstance<MutableSet<Class<out DbEntity>>>()
        }
        val violations = HibernateNPlusOneJoinDetector.findNPlusOneJoins(entities).map { it.toString() }

        val nonBaselineViolations = violations - knownToOneJoinOnNonPrimaryKeyBaseline

        assertThat(nonBaselineViolations).withFailMessage {
            """The following fields use non-primary key joins which leads to the Hibernate N+1 issues:
            |${nonBaselineViolations.joinToString("\n")}
            |See: #proj-hibernate-n-plus-1 Slack channel for more details
            |
            """.trimMargin()
        }.isEmpty()

        val fixedBaselineValues = knownToOneJoinOnNonPrimaryKeyBaseline - violations

        assertThat(fixedBaselineValues)
            .withFailMessage {
                """Excessive suppressions are found for ${this::class.simpleName}.${this::knownToOneJoinOnNonPrimaryKeyBaseline.name}, the following are to be deleted:
            |${fixedBaselineValues.joinToString("\n")}
            |
            |The following should remain:
            |override val ${this::knownToOneJoinOnNonPrimaryKeyBaseline.name} = setOf(
            |  "${violations.sorted().joinToString("\",\n  \"") { it.replace("$", "\\$") }}",
            |)
            |
            |See: #proj-hibernate-n-plus-1 Slack channel for more details
            |
                """.trimMargin()
            }
            .isEmpty()
    }

    @Test
    open fun `LAZY _ToOne joins should not ignore missing rows`() {
        val baseline = knownLazyToOneIgnoringNotFoundBaseline ?: return
        val entities = withInjector { injector ->
            injector.getInstance<MutableSet<Class<out DbEntity>>>()
        }
        val violations = HibernateNPlusOneJoinDetector.findNotFoundIgnoringLazyJoins(entities).map { it.toString() }

        val nonBaselineViolations = violations - baseline

        assertThat(nonBaselineViolations).withFailMessage {
            """The following LAZY fields use @NotFound(action = NotFoundAction.IGNORE), so Hibernate loads them eagerly:
            |${nonBaselineViolations.joinToString("\n")}
            |Hibernate can't proxy an association whose target might be missing, so every load of the owning entity
            |also loads the target. Remove @NotFound(IGNORE) once production data shows no dangling references.
            |
            """.trimMargin()
        }.isEmpty()

        val fixedBaselineValues = baseline - violations

        assertThat(fixedBaselineValues)
            .withFailMessage {
                """Excessive suppressions are found for ${this::class.simpleName}.${this::knownLazyToOneIgnoringNotFoundBaseline.name}, the following are to be deleted:
            |${fixedBaselineValues.joinToString("\n")}
            |
            |The following should remain:
            |override val ${this::knownLazyToOneIgnoringNotFoundBaseline.name} = setOf(
            |  "${violations.sorted().joinToString("\",\n  \"") { it.replace("$", "\\$") }}",
            |)
            |
                """.trimMargin()
            }
            .isEmpty()
    }

    /**
     * Creates an [Injector] for the service, prepares its database state, invokes [block] with it,
     * and then closes the injector's [AutoCloseable]s (mirroring the teardown in
     * [verifyStartUpAndShutdown]) so that resources allocated during binding do not leak between
     * tests.
     */
    protected fun <T> withInjector(vararg overrides: Module, block: (Injector) -> T): T =
        withServiceInjector(serviceModule = serviceModule, overrides = overrides, block = block)

    /**
     * Like [withInjector] but uses a caller-provided [serviceModule] instead of the one passed to
     * the constructor. Use this when a test needs a distinct deployment variant whose multibindings
     * should not be unioned with the default module's (which would happen if the variant were
     * installed as an override on top of the default).
     */
    protected fun <T> withServiceInjector(
        serviceModule: Module,
        vararg overrides: Module,
        block: (Injector) -> T,
    ): T {
        val injector = Guice.createInjector(Modules.override(additionalModules + serviceModule).with(*overrides))
        try {
            // Binding-focused checks often create many injectors; only ensure DB existence here.
            // Deterministic clean/reset is performed in startup and schema-validation checks.
            ensureDatabaseExistsForInjector(injector)
            return block(injector)
        } finally {
            closeAutoCloseables(injector)
        }
    }

    /**
     * Closes all [AutoCloseable]s in the injector, mirroring the teardown in integration tests.
     * Closes the [ForTests]-annotated set (if bound), then [FaireExecutors] directly since
     * app-module injectors bind it outside the [ForTests] set.
     */
    private fun closeAutoCloseables(injector: Injector) {
        try {
            val testAutoCloseables = injector.getInstanceWithAnnotation<List<AutoCloseable>>(ForTests::class.java)
            for (autoCloseable in testAutoCloseables) {
                autoCloseable.close()
            }
        } catch (_: ConfigurationException) {
            // @ForTests AutoCloseable set not bound in this injector
        }
        try {
            injector.getInstance<FaireExecutors>().close()
        } catch (_: ConfigurationException) {
            // FaireExecutors not bound in this injector
        }
    }

    protected fun createDatabaseIfMissing(injector: Injector) {
        when (databaseType) {
            DatabaseType.MYSQL -> {
                injector.getOptionalInstance(DatabaseCreator::class.java)?.createIfMissing()
                    ?: createMySqlDatabaseFromNamedBindingsIfPossible(injector)
            }
            DatabaseType.COCKROACHDB -> injector.getOptionalInstance(CockroachDatabaseCreator::class.java)?.createIfMissing()
            DatabaseType.NONE -> Unit
        }
    }

    private fun ensureDatabaseExistsForInjector(injector: Injector) {
        if (databaseType == DatabaseType.NONE) return
        withDatabasePreparationLock(injector) {
            ensureDatabaseExistsLocked(injector)
        }
    }

    private fun prepareDatabaseForStartup(injector: Injector) {
        if (databaseType == DatabaseType.NONE) return

        withDatabasePreparationLock(injector) {
            ensureDatabaseExistsLocked(injector)
            // Keep startup checks deterministic across reused workers/DBs by resetting through
            // the same migrator path used by startup verification when available.
            resetDatabaseBeforeStartup(injector)
        }
    }

    private fun prepareDatabaseForSchemaValidation(injector: Injector) {
        if (databaseType == DatabaseType.NONE) return

        withDatabasePreparationLock(injector) {
            ensureDatabaseExistsLocked(injector)
            // Schema validation must always reflect the migration set on this branch, not any
            // leftovers in a reused worker DB.
            forceCleanAndApplyMigrationsIfPossible(injector)
        }
    }

    private fun ensureDatabaseExistsLocked(injector: Injector) {
        val preparationKey = databasePreparationKey(injector)
        if (createdDatabases.contains(preparationKey)) return
        createDatabaseIfMissing(injector)
        createdDatabases.add(preparationKey)
    }

    protected fun resetDatabaseBeforeStartup(injector: Injector) {
        // In standard JUnit test rules, TestMigratorService runs at lifecycle startup and calls
        // TestDatabaseResetter.resetDatabase() before test code interacts with migrations.
        // ServiceBindingBaseTest directly boots ServiceManager, so that normal test-rule path is
        // not guaranteed to run first; we proactively reset here to avoid startup hitting stale
        // schema_version state from another branch/baseline.
        val testDatabaseResetter = injector.getOptionalInstance(TestDatabaseResetter::class.java)
        if (testDatabaseResetter != null) {
            testDatabaseResetter.resetDatabase()
            return
        }

        // Some service-binding setups don't bind TestDatabaseResetter but do bind DatabaseMigrator.
        // For this path, always clean+apply to guarantee a deterministic schema for startup checks.
        // This avoids cases where Flyway reports no mismatch/no pending migrations against a reused DB
        // but required tables for this branch are still missing at startup.
        val databaseMigrator = injector.getOptionalInstance(DatabaseMigrator::class.java) ?: return
        logger.info("No TestDatabaseResetter bound for service-binding startup, forcing clean+apply")
        databaseMigrator.clean()
        databaseMigrator.applyMigrations()
    }

    private fun <T> Injector.getOptionalInstance(clazz: Class<T>): T? {
        return try {
            getInstance(clazz)
        } catch (_: ConfigurationException) {
            null
        }
    }

    private fun forceCleanAndApplyMigrationsIfPossible(injector: Injector) {
        val databaseMigrator = injector.getOptionalInstance(DatabaseMigrator::class.java) ?: return
        logger.info("Forcing clean+apply before unmapped-table validation")
        databaseMigrator.clean()
        databaseMigrator.applyMigrations()
    }

    private fun createMySqlDatabaseFromNamedBindingsIfPossible(injector: Injector) {
        val database = injector.getOptionalNamedBinding<String>("mysql-database") ?: return
        val username = injector.getOptionalNamedBinding<String>("mysql-username") ?: return
        val password = injector.getOptionalNamedBinding<RedactedString>("mysql-password") ?: return
        val hostname = injector.getOptionalNamedBinding<String>("mysql-hostname") ?: return
        val port = injector.getOptionalNamedBinding<String>("mysql-port")
        val portSegment = port?.let { ":$it" } ?: ""
        DriverManager.getConnection(
            "jdbc:mysql://$hostname$portSegment?useSSL=false",
            username,
            password.unsafelyDecode(),
        ).use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    "CREATE DATABASE IF NOT EXISTS `$database` CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci",
                )
            }
        }
    }

    private inline fun <reified T : Any> Injector.getOptionalNamedBinding(name: String): T? {
        return getExistingBinding(Key.get(T::class.java, Names.named(name)))?.provider?.get()
    }

    private inline fun <T> withDatabasePreparationLock(injector: Injector, block: () -> T): T {
        val lock = databasePreparationLocks.computeIfAbsent(databasePreparationKey(injector)) { Any() }
        synchronized(lock) {
            return block()
        }
    }

    private fun databasePreparationKey(injector: Injector): String {
        return when (databaseType) {
            DatabaseType.MYSQL -> {
                val database = injector.getOptionalNamedBinding<String>("mysql-database")
                val hostname = injector.getOptionalNamedBinding<String>("mysql-hostname")
                val port = injector.getOptionalNamedBinding<String>("mysql-port")
                if (database != null && hostname != null) {
                    "mysql:$hostname:${port ?: "3306"}:$database"
                } else {
                    "mysql:${this::class.java.name}"
                }
            }
            DatabaseType.COCKROACHDB -> "cockroach:${this::class.java.name}"
            DatabaseType.NONE -> "none:${this::class.java.name}"
        }
    }
}

private fun preprocessesDatabaseSourcedJob(preprocessorClass: Class<out JobsPendingPublishPreprocessor<*>>): Boolean {
    val jobType = TypeLiteral.get(preprocessorClass)
        .getSupertype(JobsPendingPublishPreprocessor::class.java)
        .type
        .let { it as? ParameterizedType }
        ?.actualTypeArguments
        ?.single()
        ?: return false
    return DatabaseSourcedMqJob::class.java.isAssignableFrom(TypeLiteral.get(jobType).rawType)
}
