# AWS ECS Fargate – Minimal Test Stack (Native, Memory Mode)

Operation analogous to the GCP VM in memory mode: **native binary**, **no
database**, workflow definitions as files on EFS, engine sessions in the heap.

| Property | Value |
|---|---|
| Region | `us-east-1` |
| Cluster | `qoc-test-cluster` |
| Service | `qoc-test-service` |
| Task definition | `qoc-test-task` |
| ECR | `336129193871.dkr.ecr.us-east-1.amazonaws.com/qoc-test-native` |
| EFS | `fs-007960e4d7fc061bf`, access point `fsap-0223840081a0b6485` |
| Workspace | `/mnt/workspace` (EFS) |
| Workflow files | `/mnt/workspace/wf` (EFS) |
| Task size | 0.5 vCPU / 1 GB |
| Auth | HTTP Basic (`opencode` / `OPENCODE_SERVER_PASSWORD`) |
| Secret | `qoc-test-secrets` (key `OPENCODE_SERVER_PASSWORD`) |

## Build and Deploy the Native Image

```bash
cd qoc

# 1. Build the native binary in memory mode (GraalVM/Mandrel required)
./deploy/gcp-native-memory/build-memory.sh

# 2. Build the image, push to ECR, roll out task definition + service
./deploy/aws-ecs-minimal/deploy-native.sh
```

The script reads the LLM values from `deploy/.env` (gitignored) and keeps the
secrets `OPENAI_API_KEY` and `OPENCODE_SERVER_PASSWORD` from the existing
task definition. It does not require Terraform state.

After rollout, the script shows the public task IP:

```bash
curl -u "opencode:$PASS" http://<IP>:8080/api/health
curl -sS http://<IP>:8080/config.js
```

The security group allows port 8080 only from the configured CIDR
(`my_ip_cidr`, default `0.0.0.0/0`). To test from another host,
temporarily add its `/32`.

## Why Basic Auth and Not Auth0?

The minimal stack has no ALB, no domain, and no TLS. The public
task IP is ephemeral; Auth0 callback URLs require a stable HTTPS URL.
OIDC therefore runs on the GCP VM behind nginx/TLS. For OIDC on ECS, first
add an ALB + ACM certificate (or a domain with TLS) and build the binary
with `QUARKUS_OIDC_ENABLED=true`.

## Determine URL, Password, and Task IP

The task IP is ephemeral and changes on every task restart. Therefore always
read URL, password, and IP fresh from AWS:

```bash
CLUSTER=qoc-test-cluster
SERVICE=qoc-test-service
REGION=us-east-1
SECRET=qoc-test-secrets

TASK=$(aws ecs list-tasks --cluster "$CLUSTER" --service-name "$SERVICE" \
  --region "$REGION" --desired-status RUNNING --query 'taskArns[0]' --output text)
ENI=$(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$TASK" \
  --region "$REGION" \
  --query 'tasks[0].attachments[0].details[?name==`networkInterfaceId`].value | [0]' \
  --output text)
IP=$(aws ec2 describe-network-interfaces --network-interface-ids "$ENI" \
  --region "$REGION" --query 'NetworkInterfaces[0].Association.PublicIp' --output text)
PASS=$(aws secretsmanager get-secret-value --secret-id "$SECRET" \
  --region "$REGION" --query SecretString --output text | jq -r .OPENCODE_SERVER_PASSWORD)

echo "URL:      http://$IP:8080/"
echo "User:     opencode"
echo "Password: $PASS"
```

`jq` is required for password extraction. Run the test commands in the same
shell context:

```bash
curl -u "opencode:$PASS" "http://$IP:8080/api/health"
curl -sS "http://$IP:8080/config.js"
```

`/` and `/api/health` require Basic Auth; `/config.js` is public.
If `curl` times out, allow your own IP in the security group for port 8080.
The password is sensitive and does not belong in the repository.

## Operations

```bash
# Logs
aws logs tail /ecs/qoc-test --follow --region us-east-1

# Roll back to an earlier native revision (e.g. :4)
aws ecs update-service --cluster qoc-test-cluster --service qoc-test-service \
  --task-definition qoc-test-task:<revision> --force-new-deployment --region us-east-1

# Note: revision :3 referenced :latest; that tag now points to
# the native image. The old image is tagged as pre-native-memory. For a
# real rollback, register a task definition with that tag.

# Stop costs
aws ecs update-service --cluster qoc-test-cluster --service qoc-test-service \
  --desired-count 0 --region us-east-1
```

## Local Emulation (JVM/Postgres, Optional)

```bash
cd deploy/aws-ecs-minimal
cp .env.example .env
# adjust .env (DB, auth, provider)
docker compose up -d --build
curl -sS http://localhost:8080/api/health
```

The local compose file still uses `Dockerfile.jvm` and PostgreSQL. It
is independent of native ECS operation.

## Notes

- `deploy-native.sh` is the source of truth for the running task definition.
  `main.tf` describes the same native memory target state; without Terraform state,
  the existing stack must be imported or rebuilt.
- The native binary is produced on the build host. The runtime image uses
  `ubuntu:24.04` so that the glibc version matches the build host.
- Shell sandbox is disabled on Fargate (`ENGINE_SHELL_SANDBOX_ENABLED=false`).
- EFS workspace and workflow files survive task restarts; sessions and
  runs do not (memory mode by design).
