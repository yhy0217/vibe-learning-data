# ExternalSecret external-secrets.io/v1 migration.
# Delete these blocks any time after every workspace has applied.

removed {
  from = module.faire_misk_app.module.faire_app_instance.kubernetes_manifest.external_secret
}

import {
  for_each = toset(["-web", "-worker"])
  to       = module.faire_misk_app.module.faire_app_instance.kubernetes_manifest.external_secret_v1[each.key]
  id       = "apiVersion=external-secrets.io/v1,kind=ExternalSecret,namespace=default,name=${module.common_local_vars.name}${each.key}-config"
}
