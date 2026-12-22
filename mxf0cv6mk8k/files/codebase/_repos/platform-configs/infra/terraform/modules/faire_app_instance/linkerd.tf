# This file configures linkerd authorization between services.
# It's used so a service can define its known/authorized upstream dependencies.

locals {
  linkerd_auth_enabled       = length(var.upstream_ingress_services) + length(var.upstream_services) > 0
  linkerd_deny_non_web_ports = var.app_type == "misk" && lookup(local.env, "linkerd_deny_non_web_ports", false)
  http_container_port_name   = "http"
  ownership_labels           = { for k, v in var.tags : k => replace(v, " ", "_") }
}

# Specify a list of pods & ports.
# Only authorized upstream clients may connect to these pods on these ports.
resource "kubernetes_manifest" "server" {
  count = local.linkerd_auth_enabled ? 1 : 0

  manifest = yamldecode(templatefile("${path.module}/files/linkerd-server.yaml.tpl", {
    access_policy = var.linkerd_access_policy,
    service       = module.common_local_vars.name
    namespace     = local.namespace,
    port          = local.http_container_port_name,
    pod_selector  = contains(local.container_types, "web") ? "app: ${var.name}-web" : "Service: ${var.tags["Service"]}"
  }))
}

# Leave without HTTPRoutes: Linkerd only auto-authorizes kubelet probe paths
# (/_liveness, /_readiness) when no HTTPRoute targets the Server.
resource "kubernetes_manifest" "server_sidecar" {
  count = local.linkerd_deny_non_web_ports && var.sidecar_type != null ? 1 : 0

  manifest = {
    apiVersion = "policy.linkerd.io/v1beta3"
    kind       = "Server"
    metadata = {
      name      = "${var.name}-sidecar"
      namespace = local.namespace
      labels    = local.ownership_labels
    }
    spec = {
      accessPolicy = "deny"
      podSelector = {
        matchLabels = {
          app-group = var.name
        }
      }
      port = local.sidecar_http_port
    }
  }
}

resource "kubernetes_manifest" "server_liveness" {
  count = local.linkerd_deny_non_web_ports ? 1 : 0

  manifest = {
    apiVersion = "policy.linkerd.io/v1beta3"
    kind       = "Server"
    metadata = {
      name      = "${var.name}-liveness"
      namespace = local.namespace
      labels    = local.ownership_labels
    }
    spec = {
      accessPolicy = "deny"
      podSelector = {
        matchLabels = {
          app-group = var.name
        }
      }
      port = tonumber(local.liveness_port)
    }
  }
}

resource "kubernetes_manifest" "server_worker" {
  count = local.linkerd_deny_non_web_ports ? 1 : 0

  manifest = {
    apiVersion = "policy.linkerd.io/v1beta3"
    kind       = "Server"
    metadata = {
      name      = "${var.name}-worker"
      namespace = local.namespace
      labels    = local.ownership_labels
    }
    spec = {
      accessPolicy = "deny"
      podSelector = {
        matchLabels = {
          app = "${var.name}-worker"
        }
      }
      port = local.http_container_port_name
    }
  }
}

# Validate specified service account(s) exist.
data "kubernetes_service_account" "upstream_service_accounts" {
  for_each = toset(var.upstream_services)
  metadata {
    name      = each.key
    namespace = local.namespace
  }
  lifecycle {
    # Validate the kubernetes_service_account must exist in primary region
    # Skip in EU region, where services instead auth some subset of the upstream services
    # Data lookups conventionally throw an error if the resource does not exist but `kubernetes` provider does not.
    postcondition {
      condition     = module.common_local_vars.is_primary_region ? self.id != "/" : true
      error_message = "Upstream service (${each.key}.${local.namespace}.serviceaccount) does not exist"
    }
  }
}

data "kubernetes_service_account" "linkerd_gateway" {
  metadata {
    name      = "linkerd-gateway"
    namespace = "linkerd-multicluster"
  }
}

# Validate ingress service account(s) exist too.
data "kubernetes_service_account" "upstream_ingress_service_accounts" {
  for_each = toset(var.upstream_ingress_services)
  metadata {
    name      = each.key
    namespace = "ingress"
  }
  lifecycle {
    # Validate the kubernetes_service_account must exist in primary region
    # Skip in EU region, where services instead auth some subset of the upstream services
    # Data lookups conventionally throw an error if the resource does not exist but `kubernetes` provider does not.
    postcondition {
      condition     = module.common_local_vars.is_primary_region ? self.id != "/" : true
      error_message = "Upstream service (${each.key}.ingress.serviceaccount) does not exist"
    }
  }
}

# Specify upstream services authorized to connect to the workload above.
resource "kubernetes_manifest" "authorization_policy" {
  count = local.linkerd_auth_enabled ? 1 : 0

  manifest = {
    apiVersion = "policy.linkerd.io/v1alpha1"
    kind       = "AuthorizationPolicy"
    metadata = {
      name      = module.common_local_vars.name
      namespace = local.namespace
      labels    = local.ownership_labels
    }
    spec = {
      targetRef = {
        group = "policy.linkerd.io"
        kind  = "Server"
        name  = kubernetes_manifest.server[0].manifest.metadata.name
      }
      requiredAuthenticationRefs = [
        {
          name  = kubernetes_manifest.mesh_tls_authentication[0].manifest.metadata.name
          kind  = "MeshTLSAuthentication"
          group = "policy.linkerd.io"
        }
      ]
    }
  }
}

resource "kubernetes_manifest" "mesh_tls_authentication" {
  count = local.linkerd_auth_enabled ? 1 : 0

  manifest = {
    apiVersion = "policy.linkerd.io/v1alpha1"
    kind       = "MeshTLSAuthentication"
    metadata = {
      name      = module.common_local_vars.name
      namespace = local.namespace
      labels    = local.ownership_labels
    }
    spec = {
      identityRefs = concat(
        # Allow linkerd gateway, if one exists, for cross-region traffic.
        var.mirror_to_other_regions && module.common_local_vars.is_primary_region ? (
          data.kubernetes_service_account.linkerd_gateway.id != "/" ? [
            {
              kind      = "ServiceAccount"
              name      = data.kubernetes_service_account.linkerd_gateway.metadata[0].name
              namespace = data.kubernetes_service_account.linkerd_gateway.metadata[0].namespace
            }
          ] : []
        ) : [],
        [for sa in data.kubernetes_service_account.upstream_ingress_service_accounts : {
          kind      = "ServiceAccount"
          name      = sa.metadata[0].name
          namespace = sa.metadata[0].namespace
        } if sa.id != "/"],
        [for sa in data.kubernetes_service_account.upstream_service_accounts : {
          kind      = "ServiceAccount"
          name      = sa.metadata[0].name
          namespace = sa.metadata[0].namespace
        } if sa.id != "/"]
      )
    }
  }
}
