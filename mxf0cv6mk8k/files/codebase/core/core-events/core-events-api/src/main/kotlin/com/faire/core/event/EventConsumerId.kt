package com.faire.core.event

@JvmInline
value class EventConsumerId private constructor(val value: String) {
    init {
        require(value.matches(FORMAT_REGEX)) {
            "consumerId '$value' must be kebab-case ([a-z0-9]+(-[a-z0-9]+)*)"
        }
        require(value.length <= MAX_LENGTH) {
            "consumerId '$value' is ${value.length} chars, max $MAX_LENGTH"
        }
    }

    companion object {
        const val MAX_LENGTH = 30
        private val FORMAT_REGEX = Regex("[a-z0-9]+(-[a-z0-9]+)*")

        fun of(value: String): EventConsumerId = EventConsumerId(value)

        /** Derives ID from consumer class name by stripping EventConsumer/Consumer suffix and kebab-casing.
         *  e.g. OrderShipmentEventConsumer → "order-shipment", PaymentsConsumer → "payments" */
        fun derive(consumerClass: Class<*>): EventConsumerId? {
            val simple = consumerClass.simpleName
                .removeSuffix("EventConsumer")
                .removeSuffix("Consumer")
            val kebab = camelToKebab(simple)
            return if (kebab.length <= MAX_LENGTH) EventConsumerId(kebab) else null
        }

        /**
         * Derives ID from replicated entity type name by stripping Db prefix, kebab-casing, and appending -repl.
         * The -repl suffix makes the consumer's purpose explicit in queue names regardless of how the class itself
         * is named — a replication consumer named "BrandProductEventConsumer" would derive "brand-product" via [derive],
         * whereas "brand-product-repl" via this function unambiguously identifies it as a replication consumer.
         * e.g. DbBrandProduct → "brand-product-repl", DbOrder → "order-repl"
         */
        fun deriveFromEntityType(entityTypeName: String): EventConsumerId? {
            val cleaned = entityTypeName
                .removePrefix("Db")
                .let { camelToKebab(it) }
            val result = "$cleaned-repl"
            return if (result.length <= MAX_LENGTH) EventConsumerId(result) else null
        }

        internal fun camelToKebab(s: String): String =
            s.replace(Regex("([a-z0-9])([A-Z])"), "$1-$2").lowercase()
    }

    override fun toString(): String = value
}
