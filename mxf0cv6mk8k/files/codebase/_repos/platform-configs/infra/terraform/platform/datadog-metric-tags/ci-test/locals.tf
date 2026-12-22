# Shared tag list locals used by metrics in this stack.
#
# These locals were migrated from the original per-stack locals during
# the datadog-metric-tags redesign. Values are preserved verbatim from
# the original source stack listed in each comment below.

locals {
  # Migrated from datadog-metric-tags-root
  buildbuddy_oci_excluded_tags = setunion(setsubtract(local.common_excluded_tags, ["instance-type", "cluster_name", "kube_cluster_name", "kube_namespace"]), ["name", "resource_id", "shape"])

  # Migrated from datadog-metric-tags-root
  common_excluded_tags = [
    "argo_rollouts_pod_template_hash",
    "aws_autoscaling_groupname",
    "aws_ec2_fleet-id",
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "container_id",
    "cluster_name",
    "dd_dedupe_id",
    "display_container_name",
    "docker_image",
    "eks_fargate_node",
    "endpoint",
    "host",
    "git.commit.sha",
    "git.repository_url",
    "iam_profile",
    "image",
    "image_id",
    "image_name",
    "image_tag",
    "instance-type",
    # "k8s.io/*",
    "k8s.io/cluster/k8s-prerelease-us-east-1",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-production-eu-central-1",
    "k8s.io/cluster/k8s-staging-eu-central-1",
    "k8s.io/cluster/k8s-staging-v2",
    "k8s.io/cluster/k8s-staging2-us-east-1",
    "karpenter.k8s.aws/ec2nodeclass",
    "karpenter.sh/nodeclaim",
    "karpenter.sh/nodepool",
    "karpenter_node_class",
    "karpenter_node_pool",
    "karpenter_node_pool_uid",
    "karpenter_nodepool",
    "kernel",
    # "kube_*"
    "kube_app",
    "kube_app_group",
    "kube_app_infra_exp",
    "kube_cluster_name",
    "kube_container_name",
    "kube_deployment",
    "kube_namespace",
    "kube_node",
    "kube_node_role",
    "kube_ownerref_kind",
    "kube_ownerref_name",
    "kube_qos",
    "kube_replica_set",
    "kube_rollout",
    "kube_service",
    # "kubernetes.io/\*",
    "kubernetes.io/cluster/k8s-prerelease-us-east-1",
    "kubernetes.io/cluster/k8s-production",
    "kubernetes.io/cluster/k8s-production-eu-central-1",
    "kubernetes.io/cluster/k8s-staging-eu-central-1",
    "kubernetes.io/cluster/k8s-staging-v2",
    "kubernetes.io/cluster/k8s-staging2-us-east-1",
    "orch_cluster_id",
    "oshift_deployment",
    "oshift_deployment_config",
    "owner",
    "pod_name",
    "pod_phase",
    "security-group",
    "short_image",
    "persistentvolumeclaim",
    "short_image",
    "vcpu",
  ]

  # Migrated from datadog-metric-tags-search-to-z
  testing_gradle_base_tags = [
    "gradle_project_path",
    "region",
    "repo",
  ]

  # Migrated from datadog-metric-tags-search-to-z
  testing_scheduler_base_tags = [
    "jenkins_url",
    "job_type",
    "kube_namespace",
    "region",
    "repo",
  ]

  # Migrated from datadog-metric-tags-search-to-z
  testing_worker_base_tags = [
    "jenkins_url",
    "job_type",
    "region",
    "repo",
  ]

}
