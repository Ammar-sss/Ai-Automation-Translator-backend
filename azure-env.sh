#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077

if [[ -f .env ]]; then
  echo ".env already exists. Edit it with: nano .env"
  exit 1
fi

read -rp  "Domain (name.region.cloudapp.azure.com): " app_domain
read -rp  "Gmail address: " mail_user
read -rsp "Gmail app password: " mail_pass; echo
read -rsp "Gemini API key: " gemini_key; echo
read -rsp "ElevenLabs API key (Enter to skip): " eleven_key; echo
read -rp  "Admin email: " admin_email

symbol='[!@#%^&*?]'
while true; do
  read -rsp "Admin password (8+ chars with A, a, 1, !): " admin_pass; echo
  if [[ ${#admin_pass} -ge 8 && $admin_pass =~ [A-Z] && $admin_pass =~ [a-z] &&
        $admin_pass =~ [0-9] && $admin_pass =~ $symbol && $admin_pass != *\'* ]]; then
    break
  fi
  echo "Too weak (and do not use a single quote). Try again."
done

cat > .env <<ENV
COMPOSE_FILE=compose.yaml:compose.azure.yaml
APP_DOMAIN=$app_domain
DB_USERNAME=postgres
DB_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -base64 32)
VERIFICATION_HMAC_SECRET=$(openssl rand -base64 32)
CORS_ALLOWED_ORIGINS=https://$app_domain
GEMINI_API_KEY=$gemini_key
ELEVENLABS_API_KEY=$eleven_key
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=$mail_user
MAIL_PASSWORD=${mail_pass// /}
MAIL_FROM=$mail_user
MAIL_SMTP_AUTH=true
MAIL_SMTP_STARTTLS=true
ADMIN_USERNAME=admin
ADMIN_EMAIL=$admin_email
ADMIN_PASSWORD='$admin_pass'
ENV

echo "Created .env"
