moved {
  from = module.faire_app_instance
  to   = module.faire_misk_app.module.faire_app_instance
}

# Move the existing shipment_trackers task into the grouped for_each map.
moved {
  from = module.dms_shipment_trackers[0]
  to   = module.dms_shipping["shipment-trackers"]
}
