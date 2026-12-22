package com.faire.settings

import com.faire.core.logging.proto.ProductArea.SHIPPING
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ShippingMigrationSetting : ObjectSettingsCollectionDefinition(SHIPPING) {
    // The *_USE_CRDB experiment flags intentionally keep defaultValue == defaultTestValue == false:
    // CRDB is not wired into the shipping test harness yet, so defaulting tests to CRDB would route
    // them at a transactor that doesn't exist. They are therefore allow-listed in
    // core-settings' same_default_value_and_test_value_baseline.txt. Follow-up once a CRDB test
    // transactor exists: flip defaultTestValue to true so tests exercise the rolled-out path, and
    // remove the baseline entries.
    val SHIPPING_ROUTING_KEY_CRDB_PROBE_FAILURE_WARNINGS_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Deprecated: no longer read. DualDatabaseRoutingKeyResolver always records CRDB probe failures. " +
            "Remove once the code that stopped reading it is deployed.",
        defaultValue = false,
        defaultTestValue = true,
    )

    // MainShippingDbMigrationConfiguration — brand- or retailer-keyed shipping entities.
    val MAIN_SHIPPING_WRITE_ENFORCEMENT_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Kill switch for MainShippingDbMigrationConfiguration write validation.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val MAIN_SHIPPING_READ_ENFORCEMENT_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, validate main shipping entity reads against the expected database routing. Off in " +
            "tests: routing is hard-coded to CockroachDB, so MySQL-only tests, such as the monolith's, would fail it.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val MAIN_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, main shipping read routing violations are recorded as ERROR invariants for " +
            "alerting instead of WARN. Read validation never throws.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val MAIN_SHIPPING_SHADOW_READS_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, MainShippingDbMigrationConfiguration reads that are routed to MySQL are also " +
            "shadowed against CRDB. Keep false until the CRDB tables are provisioned and replicating.",
        defaultValue = false,
        defaultTestValue = false,
    )

    // ThirdPartyBillingShippingDbMigrationConfiguration — third-party billing shipping tables.
    val THIRD_PARTY_BILLING_SHIPPING_USE_CRDB: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, third-party billing shipping tables route to CRDB. Single binary flip; no per-row " +
            "rollout.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val THIRD_PARTY_BILLING_SHIPPING_WRITE_ENFORCEMENT_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Kill switch for ThirdPartyBillingShippingDbMigrationConfiguration write validation.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, validate third-party billing shipping entity reads against the expected database " +
            "routing.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, third-party billing shipping read routing violations are recorded as ERROR " +
            "invariants for alerting instead of WARN. Read validation never throws.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val THIRD_PARTY_BILLING_SHIPPING_UNKEYED_LOOKUP_USE_CRDB: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, third-party billing unkeyed lookups / scans hard-route to CRDB. " +
            "Flip only after THIRD_PARTY_BILLING_SHIPPING_USE_CRDB is on and GER/backfill is ready.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val THIRD_PARTY_BILLING_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, DualDatabaseRoutingKeyResolver subclasses gated on " +
            "ThirdPartyBillingShippingDbMigrationConfiguration probe CRDB during key resolution. Must be true " +
            "before THIRD_PARTY_BILLING_SHIPPING_USE_CRDB routes any traffic to CRDB.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val THIRD_PARTY_BILLING_SHIPPING_SHADOW_READS_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, ThirdPartyBillingShippingDbMigrationConfiguration reads that are routed to MySQL are " +
            "also shadowed against CRDB. Keep false until the CRDB tables are provisioned and replicating.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028: ExperimentSetting<Boolean, String> by experiment(
        identifierType = SettingIdentifierType.StringIdentifier,
        docs = "When true, scheduled-pickup shipping entities route to CRDB instead of MySQL for this owner " +
            "(retailer token for return pickups, otherwise brand token).",
        defaultValue = false,
        defaultTestValue = false,
        notifyAfter = "2027-02-01",
    )

    val SCHEDULED_PICKUP_SHIPPING_WRITE_ENFORCEMENT_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Kill switch for ScheduledPickupShippingDbMigrationConfiguration write validation.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, validate scheduled-pickup shipping entity reads against the expected database routing.",
        defaultValue = false,
        defaultTestValue = true,
    )

    val SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, scheduled-pickup shipping read routing violations are recorded as ERROR " +
            "invariants for alerting instead of WARN. Read validation never throws.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val SCHEDULED_PICKUP_SHIPPING_UNKEYED_LOOKUP_USE_CRDB: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, scheduled-pickup unkeyed lookups / cross-owner scans hard-route to CRDB. " +
            "Flip only after SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028 is fully rolled out and GER/backfill is ready.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val SCHEDULED_PICKUP_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, DualDatabaseRoutingKeyResolver subclasses gated on " +
            "ScheduledPickupShippingDbMigrationConfiguration probe CRDB during key resolution. Must be true " +
            "before SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028 routes any traffic to CRDB.",
        defaultValue = false,
        defaultTestValue = false,
    )

    val SCHEDULED_PICKUP_SHIPPING_SHADOW_READS_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, ScheduledPickupShippingDbMigrationConfiguration reads that are routed to MySQL are " +
            "also shadowed against CRDB. Keep false until the CRDB tables are provisioned and replicating.",
        defaultValue = false,
        defaultTestValue = false,
    )
}
