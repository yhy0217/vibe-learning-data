package com.faire.core.event

import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.core.event.ServiceEventFixture.EventIdentifier
import com.faire.core.event.ServiceEventFixture.States
import com.faire.core.inject.typeLiteral
import com.faire.core.time.Clock
import com.faire.proto.settings.AudienceProfile
import com.faire.settings.FakeAudienceProfileLookup
import com.faire.settings.audience.AudienceProfileDynamoDbTableWrapper
import com.faire.settings.audience.toMaterialized
import com.faire.stateful_fake.StatefulFake
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.inject.TypeLiteral
import com.google.inject.util.Types
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import java.lang.reflect.Type
import java.util.Objects
import java.util.concurrent.ConcurrentHashMap
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.instanceParameter
import kotlin.reflect.full.isSubtypeOf
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.full.starProjectedType

/**
 * Provides a common mechanism for managing events from a secondary service. This class should be used to create and
 * publish events that are intended to come from other Faire services in a service-to-service environment (i.e. S2S).
 *
 * For example, if a `search` test needs to create a `Product`, using `ServiceEventFixture.createProduct(...)`
 * creates and stores events in a [com.faire.scenario.TestScenario]-safe way such that events are recreated when loaded
 * in a scenario.
 *
 * ## Extending [ServiceEventFixture]
 *
 * To extend [ServiceEventFixture], use extension functions and create new [EventIdentifier] properties. For example, to
 * create a new event type `ProductCreationEvent` which is tracked via `Token<PRODUCT>`:
 *
 * ```kotlin
 * // Define a new event identifier for the event type to
 * // track the types it uses:
 * // * The `K` type is the key used to **uniquely** identify
 * //   the event.
 * // * The `E` type is the event type that is being tracked.
 * private val PRODUCT_CREATION by eventIdentifier<
 *      Token<PRODUCT>,
 *      ProductCreationEvent,
 *   >()
 *
 * // Define the create method. This is called in tests to
 * // create/publish the event.
 * fun ServiceEventFixture.createProductCreation(
 *     productToken: Token<PRODUCT>,
 *     brandToken: Token<BRAND>,
 *     createdAt: DateTime = clock.currentDateTime(),
 *     source: ProductCreationSource = BRAND_PORTAL,
 * ): ProductCreationEvent {
 *   return createEvent(PRODUCT_CREATION, productToken) {
 *     ProductCreationEvent(
 *         token = productToken,
 *         brandToken = brandToken,
 *         time = createdAt,
 *         source = source,
 *     )
 *   }
 * }
 *
 * // Define the update method. When a simulated update is
 * // needed, this method is called and will republish events
 * // after updating. This method will handle bumping the
 * // `version` property if required for the event.
 * fun ServiceEventFixture.updateProductCreation(
 *     token: Token<PRODUCT>,
 *     eventModifier: (event: ProductCreationEvent) -> ProductCreationEvent,
 * ): ProductCustomizationEvent = updateEvent(PRODUCT_CREATION, token, eventModifier)
 * ```
 *
 * Searching for usages of [createEvent], [updateEvent] and [ServiceEventFixture.eventIdentifier] will show other examples to build off.
 *
 * ### Definition location
 *
 * Please define test fixtures with the emitting service. For example, for `ProductEvent` it is current emitted by
 * `catalogs` service. Thus, we define the test fixtures for `ProductEvent` within `catalogs-client` Gradle project.
 *
 * ### CerGer events
 *
 * [GerCerVersionedEntityEvent] payloads default to `performCerReplication = true` so fixture-published events
 * populate replicas (tests do not run GER). Override on create with the `performCerReplication` parameter; override
 * on update in the event modifier, after the default is applied (same order as version bumping).
 */
@Singleton
class ServiceEventFixture @Inject internal constructor(
    private val eventBus: TestEventBus,
    private val audienceProfileDynamoDbTableWrapper: AudienceProfileDynamoDbTableWrapper,
    private val fakeAudienceProfileLookup: FakeAudienceProfileLookup,
    val clock: Clock,
    val tokenGenerator: StatefulFakeTokenGenerator,
) : StatefulFake<States>, ResettableFake {
    /**
     * Internal state data for maintaining a [StatefulFake] implementation.
     */
    data class States(
        /** Variant map of all data for events tracked. */
        internal val data: ConcurrentHashMap<EventIdentifier<*, *>, ConcurrentHashMap<*, *>>,
    )

    /**
     * Defines an "identifier" for a specific event type [E] and a specific key type [K]. This identifier is used to store
     * and retrieve event data within [ServiceEventFixture]. These identifiers are intended to be used via
     * [eventIdentifier] methods as delegate properties.
     *
     * **Note:** Only [identifier] is considered for equality. By using a `data class`, we get serialization for "free,"
     * and a nice [toString], but unfortunately when deserialized the [keyType] and [eventType] may not be equal due to
     * class loading issues.
     */
    data class EventIdentifier<K : Any, E : Event> internal constructor(
        internal val identifier: String,
        internal val keyType: TypeLiteral<K>,
        internal val eventType: TypeLiteral<E>,
    ) {
        /**
         * Override equals to only include [identifier]. This is because when we serialize the [States] object, the
         * [TypeLiteral] may not be equal due to different class loaders.
         */
        override fun equals(other: Any?): Boolean {
            return other is EventIdentifier<*, *> && other.identifier == identifier
        }

        /**
         * Override [hashCode] to only include [identifier]. This is because when we serialize the [States] object, the
         * [TypeLiteral] may not be equal due to different class loaders.
         */
        override fun hashCode(): Int {
            return Objects.hash(identifier)
        }
    }

    private val states = States(ConcurrentHashMap())

    override fun reset() {
        states.data.clear()
    }

    private fun <K : Any, E : Event> getEventState(id: EventIdentifier<K, E>): ConcurrentHashMap<K, E> {
        @Suppress("UNCHECKED_CAST") // Safe as we only store the correct type in the map
        return states.data.getOrPut(id) { ConcurrentHashMap<K, E>() } as ConcurrentHashMap<K, E>
    }

    /**
     * Get the amount of currently registered events for [identifier].
     */
    fun <E : Event> getEventCount(identifier: EventIdentifier<*, E>): Int {
        return getEventState(identifier).size
    }

    /**
     * Get all the events for a given [id].
     */
    fun <E : Event> getEvents(id: EventIdentifier<*, E>): Collection<E> {
        // defensive copy to avoid mutation bleeding
        return getEventState(id).values.toList()
    }

    /**
     * Get the event for a given [id] and [key] pair.
     */
    fun <K : Any, E : Event> getEvent(id: EventIdentifier<K, E>, key: K): E {
        return getEventState(id).getValue(key)
    }

    /**
     * Get the event for a given [id] and [key] pair if it exists, `null` otherwise.
     */
    fun <K : Any, E : Event> getEventOrNull(id: EventIdentifier<K, E>, key: K): E? {
        return getEventState(id)[key]
    }

    /**
     * True if an event exists for a given [id] and [key] pair.
     */
    fun <K : Any, E : Event> eventExists(id: EventIdentifier<K, E>, key: K): Boolean {
        return getEventState(id).containsKey(key)
    }

    override fun captureState(): States = states

    override fun restoreState(state: States) {
        states.data.clear()
        states.data.putAll(state.data)
    }

    fun upsertSettingsAudienceProfile(token: Token<BRAND>, profile: AudienceProfile) {
        fakeAudienceProfileLookup.setAudience(token.id, profile)
        audienceProfileDynamoDbTableWrapper.upsert(mapOf(token.id to profile.toMaterialized()), this::class.simpleName!!)
    }

    /**
     * Stores and publishes the event using [TestEventBus.simulatePublish] for [id].
     *
     * [GerCerVersionedEntityEvent] values default to `performCerReplication = true`.
     */
    fun <K : Any, E : Event> createEvent(
        id: EventIdentifier<K, E>,
        storeKey: K,
        eventProvider: () -> E,
    ): E = createEvent(id, storeKey, performCerReplication = true, eventProvider = eventProvider)

    /**
     * Stores and publishes the event using [TestEventBus.simulatePublish] for [id].
     *
     * [GerCerVersionedEntityEvent] values get [performCerReplication] assigned after [eventProvider] runs.
     */
    fun <K : Any, E : Event> createEvent(
        id: EventIdentifier<K, E>,
        storeKey: K,
        performCerReplication: Boolean,
        eventProvider: () -> E,
    ): E {
        val newEvent = eventProvider()
        newEvent.assignCerReplication(performCerReplication)
        val store = getEventState(id)
        store[storeKey] = newEvent

        eventBus.simulatePublish(newEvent)

        return newEvent
    }

    /**
     * Stores and publishes [eventProviders] using [TestEventBus.simulatePublishBatch] for [id].
     *
     * [GerCerVersionedEntityEvent] values get [performCerReplication] assigned after [eventProviders] run.
     */
    fun <K : Any, E : Event> createEvents(
        id: EventIdentifier<K, E>,
        defaultEvent: E,
        keyExtractor: E.() -> K,
        performCerReplication: Boolean = true,
        eventProviders: List<(E) -> E>,
    ): List<E> {
        val events = eventProviders.map { it(defaultEvent) }
        for (event in events) { event.assignCerReplication(performCerReplication) }
        val store = getEventState(id)
        store += events.associateBy(keyExtractor)

        eventBus.simulatePublishBatch(events)

        return events
    }

    /**
     * Update the stored event for [storedKey] by calling [eventModifier]. Further, if the event is a
     * [VersionedEntityEvent], the [VersionedEntityEvent.version] value is incremented by one.
     */
    fun <K : Any, E : Event> updateEvent(
        id: EventIdentifier<K, E>,
        storedKey: K,
        eventModifier: (event: E) -> E,
    ): E {
        val store = getEventState(id)
        val existingEvent = store.getValue(storedKey)

        // Ordering looks confusing: We want to allow for calls to `updateEvent` to set a `version` and override the nice
        // default value for specific tests. Thus, bump the event version, _then_ call the modifier so the modifier can
        // reset it. The same order applies to performCerReplication: default true, then the modifier may set false.
        val preparedEvent = existingEvent.maybeBumpEventVersion(id)
        preparedEvent.enableCerReplicationByDefault()
        val updatedEvent = eventModifier(preparedEvent)

        store[storedKey] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    /**
     * Batch update the stored events for each element of [updates], which maps a key to its event modifier. Further,
     * if the events are a [VersionedEntityEvent], the [VersionedEntityEvent.version] value is incremented by one.
     */
    fun <K : Any, E : Event> updateEvents(
        id: EventIdentifier<K, E>,
        updates: Map<K, (event: E) -> E>,
    ): List<E> {
        val store = getEventState(id)

        val updatedEventsMap = updates.mapValues { (key, eventModifier) ->
            val existingEvent = store.getValue(key)
            val preparedEvent = existingEvent.maybeBumpEventVersion(id)
            preparedEvent.enableCerReplicationByDefault()
            eventModifier(preparedEvent)
        }
        val updatedEvents = updatedEventsMap.values.toList()

        store += updatedEventsMap
        eventBus.simulatePublishBatch(updatedEvents)
        return updatedEvents
    }

    private fun Event.enableCerReplicationByDefault() {
        assignCerReplication(true)
    }

    private fun Event.assignCerReplication(performCerReplication: Boolean) {
        if (this is GerCerVersionedEntityEvent) {
            this.performCerReplication = performCerReplication
        }
    }

    private fun <K : Any, E : Event> E.maybeBumpEventVersion(id: EventIdentifier<K, E>): E {
        if (this !is VersionedEntityEvent) return this

        @Suppress("UNCHECKED_CAST") // Safe as we just checked that [E] is a [VersionedEntityEvent]
        val copyFnData = getCopyFnData(id.eventType as TypeLiteral<out VersionedEntityEvent>)
        val copyFn = copyFnData.copyFn
        val versionParameter = copyFnData.versionParameter
            ?: return this

        val updatedEvent = copyFn.callBy(mapOf(copyFn.instanceParameter!! to this, versionParameter to version + 1))

        @Suppress("UNCHECKED_CAST") // known safe because of how [EventIdentifier] is created
        return updatedEvent as E
    }

    private val copyFnCache =
        ConcurrentHashMap<TypeLiteral<out VersionedEntityEvent>, CopyFnData<out VersionedEntityEvent>>()

    private data class CopyFnData<E : VersionedEntityEvent>(
        val copyFn: KFunction<E>,
        // Some versioned events are not actually versioned, so they are always zero. In that case, there is no
        // parameter.
        val versionParameter: KParameter?,
    )

    /** Provides a small cache to avoid reflection lookups for each event updated. */
    private fun <E : VersionedEntityEvent> getCopyFnData(eventClass: TypeLiteral<E>): CopyFnData<E> {
        val copyFnData = copyFnCache.computeIfAbsent(eventClass) {
            val eventType = eventClass.rawType.kotlin.starProjectedType

            @Suppress("UNCHECKED_CAST") // safe by definition of data classes
            val copyFn = eventClass.rawType.kotlin.memberFunctions
                .singleOrNull { it.name == "copy" && it.returnType.isSubtypeOf(eventType) } as? KFunction<E>
                ?: error("No `copy(...)` function found for $eventClass, is it a `data class`?")

            // Some [VersionedEntityEvent] implementations do not have a copy parameter because they are implemented as
            // constants. Thus, it can be `null`.
            val versionParameter = copyFn.parameters.singleOrNull { p ->
                p.name == VersionedEntityEvent::version.name && p.type == VersionedEntityEvent::version.returnType
            }

            CopyFnData(copyFn, versionParameter)
        }

        @Suppress("UNCHECKED_CAST") // safe by definition of loading
        return copyFnData as CopyFnData<E>
    }

    override fun getGsonTypeAdapters(): Map<Type, Any> {
        return mapOf(States::class.java to StatesDeserializer)
    }

    @VisibleForTesting
    internal object StatesDeserializer : JsonDeserializer<States> {
        // we require a special deserialization method as the type of the `Map<K, V>` in the individual maps is read from
        // the `EventIdentifier`. Gson needs some encouragement to deserialize the map correctly.
        override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): States? {
            if (json.isJsonNull) return null

            val jsonData = json.asJsonObject.get("data")

            // An empty map is encoded as a json object for some reason rather than array...
            if (jsonData.isJsonObject) return States(ConcurrentHashMap())

            check(jsonData.isJsonArray) { "Expected data to be an array or object" }

            val data = jsonData.asJsonArray.associate { pairElement ->
                val pairArray = pairElement.asJsonArray
                check(pairArray.size() == 2) { "Expected pair to have 2 elements" }

                val identifierJson = pairArray[0]
                val valueJson = pairArray[1]

                val identifier = context.deserialize<EventIdentifier<*, *>>(identifierJson, EventIdentifier::class.java)

                val mapType = Types.mapOf(identifier.keyType.type, identifier.eventType.type)
                val value = context.deserialize<Map<Any, Event>>(valueJson, mapType)

                identifier to ConcurrentHashMap(value)
            }

            return States(ConcurrentHashMap(data))
        }
    }

    companion object {
        /**
         * Creates a [EventIdentifier] for the given [eventType]. The name of the property assigned is used as value for
         * [EventIdentifier.identifier].
         *
         * ```kotlin
         * val PRODUCT by eventIdentifier<Token<PRODUCT>, ProductEvent>()
         * ```
         *
         * @see eventIdentifier
         */
        fun <K : Any, E : Event> eventIdentifier(
            keyType: TypeLiteral<K>,
            eventType: TypeLiteral<E>,
        ): ReadOnlyProperty<Any?, EventIdentifier<K, E>> {
            return ReadOnlyProperty { _, property -> EventIdentifier(property.name, keyType, eventType) }
        }

        /**
         * Creates a [EventIdentifier] for the given [K], [E] types. The name of the property assigned is used as value for
         * [EventIdentifier.identifier].
         *
         * ```kotlin
         * val PRODUCT by eventIdentifier<Token<PRODUCT>, ProductEvent>()
         * ```
         *
         * This method delegates to [eventIdentifier].
         *
         * @see eventIdentifier
         */
        inline fun <reified K : Any, reified E : Event> eventIdentifier(): ReadOnlyProperty<Any?, EventIdentifier<K, E>> {
            return eventIdentifier(typeLiteral<K>(), typeLiteral<E>())
        }
    }
}
