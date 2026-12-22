locals {
  dms_tasks = {
    # UnkeyedShipmentMigratingEntity from MainShippingDbMigrationConfiguration — same config/group as
    # brand-or-retailer-tokened below; kept as its own entry since it was already started.
    shipment-trackers = {
      tables     = ["shipment_trackers"]
      start_task = true
    }

    # BrandOrRetailerTokenedMigratingEntity + UnkeyedShipmentMigratingEntity from
    # MainShippingDbMigrationConfiguration (shipping-datamigrations-api/.../migrations/infra) — routing
    # key is the brand/retailer owner token.
    brand-or-retailer-tokened = {
      tables = [
        "shipments",
        "easy_post_end_shipper",
        "brand_shipping_address_ups_dap_carrier_account",
        "ups_dap_carrier_account_blacklist_addresses",
        "fulfillment_sync_settings",
        "fulfillment_credentials",
        "easy_post_shipments",
        "shipment_insurance_purchase_attempts",
        "shipment_document_batches",
        "shipment_documents",
        "shipment_tracking_validations",
        "shipment_physical_measurements",
        "shipment_document_uploads",
        "shipment_insurances",
        "ship_with_faire_margin_discounts",
        "physical_measurements",
        "shipment_issues",
        # Hibernate @JoinTable on DbShippingShipment.easyPostShipments (shipments <-> easy_post_shipments
        # id pairs) — no DbEntity/MigratingEntity of its own. Grouped here under shipments' routing key
        # since it is structurally a child of that entity.
        "shipments_to_easy_post_shipments",
      ]
      start_task = true
    }

    # Same routing key/config as brand-or-retailer-tokened above, added as its own task because
    # faire_dms_task tables are immutable after creation.
    brand-or-retailer-tokened-2 = {
      tables = [
        "fulfillment_centers",
        "fulfillment_inbound_shipment_containers",
        "fulfillment_inbound_shipment_items",
        "fulfillment_inbound_shipment_status_changes",
        "fulfillment_inbound_shipments",
      ]
      # GER cutover — Faire-owned (fulfillment_centers) + inbound ENABLED_FULL owns replication
      start_task = {
        production = false
        prerelease = false
        staging2   = false
      }
    }

    # ProductTokenedMigratingEntity from ProductTokenShippingDbMigrationConfiguration — routing key is
    # the product token.
    product-tokened = {
      tables = ["fulfillment_product_vendor_matches"]
      # GER cutover — ENABLED_FULL owns replication
      start_task = {
        production = false
        prerelease = false
        staging2   = false
      }
    }

    # FulfillmentOrderTokenedMigratingEntity + UnkeyedFulfillmentMigratingEntity from
    # FulfillmentOrderShippingDbMigrationConfiguration — routing key is the fulfillment order token.
    fulfillment-order-tokened = {
      tables = [
        "fulfillment_requests",
        "fulfillment_request_items",
        "fulfillment_shipments",
        "fulfillment_shipment_items",
      ]
      # GER cutover — ENABLED_FULL owns replication
      start_task = {
        production = false
        prerelease = false
        staging2   = false
      }
    }

    scheduled-pickups = {
      tables = [
        "scheduled_pickups",
        "scheduled_pickup_shipments",
        "pickup_supported_postal_codes",
      ]
      start_task = {
        production = false
        prerelease = false
        staging2   = false
      }
    }
  }

  # Flat list for cockroachdb_users grants — must cover every table in dms_tasks.
  dms_tables = flatten([for task in values(local.dms_tasks) : task.tables])

  # Resolve start_task (scalar bool, or a map keyed by environment name) to a plain bool per task.
  # This must happen here rather than inline in the module block below: once start_task's type
  # differs across entries, local.dms_tasks itself is a non-uniform object, and OpenTofu can't
  # unify that against the `{}` fallback in the module's for_each. Resolving it into this local
  # first keeps every entry's shape identical, so for_each sees a uniform map again.
  dms_tasks_resolved = {
    for name, task in local.dms_tasks : name => {
      tables = task.tables
      start_task = (
        can(tobool(task.start_task))
        ? tobool(task.start_task)
        : lookup(task.start_task, module.common_local_vars.environment, false)
      )
    }
  }
}

check "dms_tables_unique_across_tasks" {
  assert {
    condition     = length(local.dms_tables) == length(toset(local.dms_tables))
    error_message = "Each table may only appear in one entry of local.dms_tasks."
  }
}

module "dms_shipping" {
  # Staging excluded while tearing down CRDB users (DMS target user/password live there).
  for_each = (
    local.uses_infra &&
    module.common_local_vars.is_primary_region &&
    module.common_local_vars.environment != "staging"
  ) ? local.dms_tasks_resolved : {}

  source  = "spacelift.io/faire/faire_dms_task/default"
  version = "~> 2.0"

  name                     = each.key
  replication_instance_arn = data.terraform_remote_state.backend.outputs.dms_replication_instance_arn

  target_endpoint = {
    host              = local.cockroach_outputs.db_hostname
    database_name     = local.cockroach_outputs.db_name
    username          = "dms_target_shipping"
    ssm_password_path = "/${module.common_local_vars.environment}/shipping/external/COCKROACH_DMS_TARGET_PASSWORD"
  }

  tables     = each.value.tables
  start_task = each.value.start_task

  tags = module.common_local_vars.tags
}
