module "backend_external_rds_access" {
  source  = "spacelift.io/faire/backend_external_rds_access/default"
  version = "~> 2.1"

  environment                    = module.common_local_vars.environment
  name                           = module.common_local_vars.name
  db_name                        = data.terraform_remote_state.backend.outputs.backend_app_infra_outputs.rds_cluster_db_name
  db_app_user_name_suffix        = module.common_local_vars.environment == module.common_local_vars.infrastructure_name ? "" : module.common_local_vars.environment
  rds_cluster_engine             = data.terraform_remote_state.backend.outputs.backend_app_infra_outputs.rds_cluster_engine
  rds_cluster_hostname_read_only = data.terraform_remote_state.backend.outputs.backend_app_infra_outputs.rds_db_hostname_read_only

  read_tables = [
    "brands",
    "brand_orders",
    "retailers",
    "addresses",
    "brand_shipping_carriers",
    "ship_with_faire_available_services_overrides"
  ]

  read_write_tables = [
    "shipments",
    "shipment_issues",
    "ship_with_faire_margin_discounts",
    "brand_milestones",
    "brand_shipping_address_ups_dap_carrier_account",
    "brand_shipping_preferences",
    "auto_reimbursement_profiles",
    "shipment_document_batches",
    "shipment_document_uploads",
    "shipment_documents",
    "shipment_insurances",
    "shipment_insurance_purchase_attempts",
    "shipment_trackers",
    "shipment_tracking_validations",
    "task_runs",
    "third_party_billing_account_numbers",
    "third_party_billing_profiles",
    "job_tickets",
    "shipments_to_easy_post_shipments",
    "easy_post_shipments",
    "fulfillment_requests",
    "fulfillment_request_items",
    "fulfillment_shipments",
    "fulfillment_product_vendor_matches",
    "fulfillment_credentials",
    "fulfillment_sync_settings",
    "fulfillment_shipment_items",
    "fulfillment_centers",
    "fulfillment_inbound_shipments",
    "fulfillment_inbound_shipment_containers",
    "fulfillment_inbound_shipment_items",
    "fulfillment_inbound_shipment_status_changes",
    "physical_measurements",
    "shipment_physical_measurements",
    "shipment_tracker_associations",
    "easy_post_end_shipper",
    "tracked_data_shipping_rates",
    "ups_dap_carrier_account_blacklist_addresses",
    "scheduled_pickups",
    "scheduled_pickup_shipments",
    "pickup_supported_postal_codes",
    "ups_sftp_input_shipments",
    "ups_sftp_lead_tn_input_shipments",
    "ups_sftp_processed_files"
  ]

  providers = {
    mysql = mysql.backend
    aws   = aws
  }
}

moved {
  from = module.backend_external_rds_access[0]
  to   = module.backend_external_rds_access
}

# Moving the existing grant updates it in place (GRANT only). Without this, the old grant's
# REVOKE SELECT can run after the new grant and leave shipping without SELECT on the table.
moved {
  from = module.backend_external_rds_access.mysql_grant.app_user_read["web.pickup_supported_postal_codes"]
  to   = module.backend_external_rds_access.mysql_grant.app_user_read_write["web.pickup_supported_postal_codes"]
}

moved {
  from = module.backend_external_rds_access.mysql_grant.app_user_read["worker.pickup_supported_postal_codes"]
  to   = module.backend_external_rds_access.mysql_grant.app_user_read_write["worker.pickup_supported_postal_codes"]
}
