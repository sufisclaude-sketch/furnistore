# ADR-0008: AWS hosting with on-prem portability

- Status: Proposed — **deferred**: development and testing run locally first (Docker Compose);
  this ADR applies when we move to AWS. Region and data residency are decided at that point.
- Date: 2026-12-02

## Context

The SaaS needs managed infrastructure to keep the ops load low. The same product must install on
a client's Kubernetes or OpenShift cluster on their intranet. Saudi and Indian tenants may have
data-residency requirements (Saudi PDPL and government cloud rules, India DPDP Act).

## Decision

1. **AWS** hosts the SaaS. Compute on **Amazon EKS** (Kubernetes), not ECS, so the same Helm
   charts run on OpenShift/on-prem.
2. Managed data services, chosen because each has a portable open-source equivalent:

   | Need | AWS | Portable equivalent |
   |---|---|---|
   | PostgreSQL | Aurora PostgreSQL 18 (or RDS PostgreSQL 18) | PostgreSQL 18 |
   | Kafka | Amazon MSK 4.2.x (KRaft) | Apache Kafka / Strimzi |
   | Cache | ElastiCache (Redis OSS 7.2 or Valkey, chosen at the move) | Redis |
   | Objects | S3 (SSE-KMS, versioning) | MinIO (ADR-0009) |
   | Secrets | Secrets Manager + KMS | Vault / Kubernetes Secrets |
   | Edge | CloudFront + AWS WAF + ALB | Ingress / OpenShift Route |

3. Apps use only portable APIs: JDBC/PostgreSQL, Kafka protocol, Redis protocol, S3 API, OIDC.
   No AWS SDK calls outside an infrastructure adapter (S3 client configured with endpoint
   override; secrets injected as env/files by External Secrets Operator).
4. Access from pods via **EKS Pod Identity / IRSA**; no long-lived AWS keys.
5. **Terraform** for all AWS resources (state in S3 with locking), one workspace per environment
   (`dev`, `staging`, `prod`), separate AWS accounts per environment under AWS Organizations.
6. **Helm** chart per service plus an umbrella chart; values files `values-aws.yaml`,
   `values-onprem.yaml`, `values-openshift.yaml`. GitHub Actions builds, scans and pushes images
   to ECR; deploys via Helm (Argo CD is an option later).
7. Region: decided before the AWS move, based on data-residency rules. Design supports **one regional
   stack per jurisdiction** (e.g. one for Saudi tenants, one for Indian tenants) with the same
   Terraform modules, because shared-database tenancy cannot span regions.
8. Network: VPC across 3 AZs, private subnets for EKS and data, VPC endpoints for S3, ECR, Secrets
   Manager, STS; NAT only for third-party calls (ZATCA, IRP, email).

## Consequences

- Managed services remove most database/broker operations; cost is higher than self-running
  everything on EC2, lower than the staff time saved.
- EKS is more complex than ECS Fargate but is the price of one deployment model for SaaS and on-prem.
- Multi-region per jurisdiction multiplies fixed costs; start with one region unless residency
  rules force a second.

## Alternatives considered

- **ECS Fargate**: simpler on AWS, but a second deployment model for on-prem.
- **Self-managed Kafka/PostgreSQL on EKS in AWS too**: one model everywhere, but more ops work.
- **Azure / GCP / local Saudi cloud provider**: viable; Terraform modules would be rewritten.
  Revisit if residency rules or a large client require it.
