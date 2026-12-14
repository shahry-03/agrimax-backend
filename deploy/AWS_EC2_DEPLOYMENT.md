# Deploying AgriMax Backend on AWS EC2

This guide deploys `Agrimax-Backend` on an AWS EC2 instance using:
- **Docker + Docker Compose** (`docker-compose.prod.yml`)
- **Caddy** (`deploy/Caddyfile`) for automatic HTTPS (Let's Encrypt) and WebSocket (`/ws/voice/stream`) reverse proxying
- **Neon PostgreSQL** (existing external database)
- **GitHub Actions + GHCR** (`.github/workflows/deploy-aws-ec2.yml`) for automated builds & deployments

---

## 1. Launch the EC2 Instance

In the **AWS Console → EC2 → Launch instance**:

1. **Name**: `agrimax-backend-prod`
2. **AMI**: **Ubuntu Server 24.04 LTS** (64-bit x86)
3. **Instance type**:
   - **Recommended Live Demo (100+ concurrent users)**: `t3.large` (2 vCPU, 8 GB RAM — paired with `BACKEND_MEM_LIMIT=4g`)
   - **Free Tier / Light Dev**: `t2.micro` or `t3.micro` (1 GB RAM — set `BACKEND_MEM_LIMIT=768m` in `/opt/agrimax/.env`)
4. **Key pair**: Create or select an `.pem` key pair (e.g., `agrimax-ec2.pem`) and keep it safe.
5. **Network / Security Group inbound rules**:
   - **SSH (TCP 22)**: Source `My IP` (or `0.0.0.0/0` if GitHub Actions runners will SSH from changing IPs — note GitHub-hosted runners use dynamic IPs, so TCP 22 must allow SSH from GitHub Actions or use a self-hosted/OIDC setup)
   - **HTTP (TCP 80)**: Source `0.0.0.0/0` (needed for HTTP traffic and Let's Encrypt HTTP-01 challenge)
   - **HTTPS (TCP 443)**: Source `0.0.0.0/0`
6. **Storage**: `20 GiB` `gp3` root EBS volume.
7. **Elastic IP**: Under **EC2 → Elastic IPs → Allocate Elastic IP address**, allocate an IP and **Associate** it with your EC2 instance so its public IP never changes on reboot.

---

## 2. Bootstrap the EC2 Server (One-Time Setup)

SSH into your EC2 instance from your local machine:

```bash
chmod 400 ~/Downloads/agrimax-ec2.pem
ssh -i ~/Downloads/agrimax-ec2.pem ubuntu@<EC2_PUBLIC_IP>
```

Copy and run `deploy/ec2-setup.sh` on the EC2 instance (or paste it / clone the repo temporarily):

```bash
curl -fsSL https://raw.githubusercontent.com/shahry-03/agrimax-backend/main/deploy/ec2-setup.sh -o ec2-setup.sh
chmod +x ec2-setup.sh
./ec2-setup.sh
```

> **Note:** If your repository is private, copy the script from your local machine instead:
> `scp -i ~/Downloads/agrimax-ec2.pem deploy/ec2-setup.sh ubuntu@<EC2_PUBLIC_IP>:~/`
> Then run `chmod +x ~/ec2-setup.sh && ~/ec2-setup.sh`.

Log out and log back in (or run `newgrp docker`) so the `docker` group membership applies.

---

## 3. Create `/opt/agrimax/.env` on EC2

On the EC2 instance, create `/opt/agrimax/.env`:

```bash
nano /opt/agrimax/.env
```

Generate strong secrets locally or on EC2:

```bash
openssl rand -base64 64   # Use for JWT_SECRET
openssl rand -hex 32      # Use for PAYMENTS_WEBHOOK_SECRET
```

### Option A: Production with Custom Domain + Automatic HTTPS (Recommended)

1. In your DNS provider (Route 53, Cloudflare, Namecheap, etc.), create an **A record**:
   - **Name**: `api` (for `api.yourdomain.com`)
   - **Value**: `<EC2_ELASTIC_IP>`
   - If using Cloudflare DNS, start with DNS-only (grey cloud) until Caddy issues the Let's Encrypt certificate.
2. Fill `/opt/agrimax/.env`:

```dotenv
# Caddy automatic HTTPS domain
DOMAIN=api.yourdomain.com
BACKEND_IMAGE=ghcr.io/shahry-03/agrimax-backend:latest
BACKEND_MEM_LIMIT=4g

# Neon PostgreSQL (use pooled -pooler endpoint with sslmode=require)
DB_URL=jdbc:postgresql://<your-neon-host>-pooler.<region>.aws.neon.tech/neondb?sslmode=require
DB_USERNAME=<your-neon-username>
DB_PASSWORD=<your-neon-password>

# Security
JWT_SECRET=<generated-base64-secret>
PAYMENTS_WEBHOOK_SECRET=<generated-hex-secret>
RATE_LIMIT_ENABLED=true

# HTTPS cross-origin refresh cookies (e.g., frontend on Vercel + backend on AWS)
COOKIE_SECURE=true
COOKIE_SAME_SITE=None
COOKIE_DOMAIN=

# CORS & Frontend URL (exact origin, no trailing slash)
CORS_ALLOWED_ORIGINS=https://yourdomain.com,https://www.yourdomain.com
FRONTEND_BASE_URL=https://yourdomain.com

# AI & Voice
GEMINI_API_KEY=<your-gemini-key>
GROQ_API_KEY=<your-groq-key-or-empty>
OPENAI_API_KEY=
AZURE_TTS_API_KEY=
AZURE_TTS_REGION=eastus
VOICE_MOCK_STT=false

# SMTP Mail
MAIL_HOST=<smtp-host>
MAIL_PORT=587
MAIL_USERNAME=<smtp-user>
MAIL_PASSWORD=<smtp-pass>
MAIL_FROM=noreply@yourdomain.com

# Admin Bootstrap (set true only once if creating initial admin, then set false)
ADMIN_BOOTSTRAP_ENABLED=false
ADMIN_EMAIL=admin@yourdomain.com
ADMIN_PASSWORD=
```

### Option B: Temporary HTTP-by-IP Testing (Before Domain Setup)

If you want to test immediately using `http://<EC2_PUBLIC_IP>` before configuring a domain:

```dotenv
DOMAIN=:80
COOKIE_SECURE=false
COOKIE_SAME_SITE=Lax
CORS_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:5173
FRONTEND_BASE_URL=http://localhost:3000
```

> **Important:** Browsers block `Secure` cookies over plain `http://` and require HTTPS (`COOKIE_SECURE=true`, `COOKIE_SAME_SITE=None`) for cross-origin cookie-based refresh tokens in production. Switch to Option A as soon as your domain is ready.

Lock down file permissions on `.env`:

```bash
chmod 600 /opt/agrimax/.env
```

---

## 4. Configure GitHub Secrets for Automated CI/CD

In your GitHub repository (**Settings → Secrets and variables → Actions → New repository secret**), add:

| Secret | Value |
|---|---|
| `EC2_HOST` | Your EC2 Elastic IP (or domain) |
| `EC2_USER` | `ubuntu` |
| `EC2_SSH_KEY` | Full contents of your `.pem` private key (`-----BEGIN RSA PRIVATE KEY----- ...`) |
| `GHCR_TOKEN` | *(Only if your repo/GHCR package is private)* A GitHub Personal Access Token (classic) with `read:packages` scope |

Push your changes to `main` (or trigger **Actions → Deploy AgriMax Backend to AWS EC2 → Run workflow**).

### Manual Deploy Alternative (Without GitHub Actions)

If you prefer building and running directly on EC2 (recommended only on `t3.small`+ with ≥2 GB RAM):

```bash
scp -i ~/Downloads/agrimax-ec2.pem docker-compose.prod.yml ubuntu@<EC2_PUBLIC_IP>:/opt/agrimax/
scp -i ~/Downloads/agrimax-ec2.pem deploy/Caddyfile ubuntu@<EC2_PUBLIC_IP>:/opt/agrimax/deploy/
```

Or clone the repo into `/opt/agrimax` and run:

```bash
cd /opt/agrimax
docker compose -f docker-compose.prod.yml up -d --build
```

---

## 5. Connect the Frontend (`agrimax-frontend`)

In your frontend deployment (Vercel / Netlify / S3+CloudFront), set:

```dotenv
VITE_API_BASE_URL=https://api.yourdomain.com
```

Make sure the frontend's exact origin (`https://your-frontend-domain.com`) is listed in `CORS_ALLOWED_ORIGINS` in `/opt/agrimax/.env` on EC2, then restart the backend if you changed `.env`:

```bash
cd /opt/agrimax && docker compose -f docker-compose.prod.yml up -d --force-recreate backend
```

---

## 6. Verification & Operations

### Health Check

```bash
# With domain (HTTPS)
curl -i https://api.yourdomain.com/actuator/health

# With EC2 IP (HTTP)
curl -i http://<EC2_PUBLIC_IP>/actuator/health
```

Expected response:
```json
{"status":"UP"}
```

### Load Testing (100 Concurrent Users)

Run the k6 smoke/load test from your laptop or a separate machine against the deployed API:

```bash
k6 run -e BASE_URL=https://api.yourdomain.com deploy/load-test.js
```

To also verify authenticated endpoints (marketplace & wallet) under load, pass a JWT access token:

```bash
k6 run -e BASE_URL=https://api.yourdomain.com -e AUTH_TOKEN="<jwt>" deploy/load-test.js
```

Admin metrics (`hikaricp.*`, `jvm.memory.*`, `tomcat.threads.*`) are exposed on `/actuator/metrics` (requires an `ADMIN` Bearer token).

### Useful Commands on EC2

```bash
cd /opt/agrimax

# View running containers & health status
docker compose -f docker-compose.prod.yml ps

# Tail backend logs
docker compose -f docker-compose.prod.yml logs -f --tail=100 backend

# Tail Caddy reverse proxy / TLS logs
docker compose -f docker-compose.prod.yml logs -f --tail=100 caddy

# Restart after editing /opt/agrimax/.env
docker compose -f docker-compose.prod.yml up -d --force-recreate
```

### Troubleshooting

- **Caddy fails to issue TLS certificate**: Verify your DNS A record points to the Elastic IP, port `80` and `443` are open in the EC2 Security Group, and `DOMAIN` in `/opt/agrimax/.env` matches the DNS record.
- **Container exits with code 137 (OOM)**: Confirm swap is active (`swapon --show`) or upgrade EC2 from `t2.micro`/`t3.micro` to `t3.small` and set `BACKEND_MEM_LIMIT=1280m`.
- **CORS or 401 on refresh token**: Ensure `CORS_ALLOWED_ORIGINS` has no trailing slash and matches the frontend origin exactly, and with HTTPS set `COOKIE_SECURE=true` and `COOKIE_SAME_SITE=None`.
- **`DevController` routes return 404**: Expected in production—`SPRING_PROFILES_ACTIVE=prod` disables `@Profile("!prod")` dev endpoints.
