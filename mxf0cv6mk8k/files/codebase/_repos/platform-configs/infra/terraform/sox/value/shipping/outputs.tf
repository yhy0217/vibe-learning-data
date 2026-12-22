output "rds_cluster_endpoint" {
  description = "The endpoint of the RDS cluster, assuming it exists"
  value       = local.faire_app_infra_outputs.rds_cluster_endpoint
  sensitive   = true
}

output "faire_app_infra_outputs" {
  sensitive = true
  value     = local.faire_app_infra_outputs
}
