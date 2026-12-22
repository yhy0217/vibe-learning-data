package com.faire.backfila.client.throttle

/** In-memory [ThrottleStateStore] that several signals can share, like pods sharing DynamoDB. */
internal class FakeThrottleStateStore : ThrottleStateStore {
    val health: MutableMap<String, SharedHealth> = mutableMapOf()
    var unavailable: Boolean = false

    var healthReads: Int = 0
        private set

    override fun readHealth(resource: String): SharedHealth? {
        healthReads++
        return if (unavailable) null else health[resource]
    }

    override fun writeHealth(resource: String, health: SharedHealth) {
        if (unavailable) {
            return
        }
        val current = this.health[resource]
        if (current == null || current.sampledAtMillis < health.sampledAtMillis) {
            this.health[resource] = health
        }
    }
}
