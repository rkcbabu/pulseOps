terraform {
  required_version = ">= 1.5.0"
  required_providers {
    kubernetes = {
      source  = "hashicorp/kubernetes"
      version = "~> 2.35"
    }
  }
}

provider "kubernetes" {
  config_path    = "~/.kube/config"
  config_context = "kind-pulseops-dev"
}

resource "kubernetes_namespace" "pulseops_sandbox" {
  metadata {
    name = "pulseops-tf"
    labels = {
      managed-by = "terraform"
      project    = "pulseops"
    }
  }
}

resource "kubernetes_resource_quota" "sandbox_quota" {
  metadata {
    name      = "pulseops-quota"
    namespace = kubernetes_namespace.pulseops_sandbox.metadata[0].name
  }
  spec {
    hard = {
      "requests.memory" = "512Mi"
      "limits.memory"   = "1Gi"
      "pods"            = "4"
    }
  }
}