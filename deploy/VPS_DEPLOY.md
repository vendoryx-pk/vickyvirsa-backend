# VPS live deploy — app on VPS, DB on Neon

Purani VPS Postgres drop ho chuki hai. Backend JAR VPS pe chalta hai; data Neon pe rehta hai.

## 0) Neon pe migrations (ek baar / missing ho to)

Neon SQL Editor ya `psql` se (order matter karta hai jahan noted):

```text
sql/guest_checkout_columns.sql
sql/customers_profile_columns.sql
sql/customers_phone_allow_local_and_e164.sql
sql/orders_status_add_packed.sql
sql/order_status_history_customer_note.sql
sql/delivery_settings.sql
sql/categories_two_level.sql
sql/products_free_delivery.sql
sql/social_proof_indexes.sql
```

Pehle se chal chuki files skip / IF NOT EXISTS safe hain mostly.

**Naye features (zaroori agar pehle nahi chalaye):**
- `products_free_delivery.sql` → `products.free_delivery` (per-product free delivery)
- `social_proof_indexes.sql` → sold-this-week / viewing stats indexes

## 1) Local machine — build JAR

```bash
mvn clean package -DskipTests
# artifact: target/vendoryx-backend.jar
```

## 2) VPS — Java 17

```bash
sudo apt update
sudo apt install -y openjdk-17-jre-headless
java -version   # 17.x
```

## 3) VPS — folders + env

```bash
sudo mkdir -p /opt/vickyvirsa/backend /etc/vickyvirsa
sudo nano /etc/vickyvirsa/backend.env
# → deploy/backend.env.example ki values bharo (Neon URL + secrets)
sudo chmod 600 /etc/vickyvirsa/backend.env
```

Important LIVE values:

- `DB_URL` / `DB_USER` / `DB_PASSWORD` → **Neon** (sslmode=require)
- `CORS_ALLOWED_ORIGINS` → `https://vickyvirsa.com,https://www.vickyvirsa.com,...`
- `ADMIN_URL` → `https://vickyvirsa.com/admin/orders`
- `PORT` → `8080` (ya nginx reverse-proxy ke peeche jo port use karo)

## 4) Upload JAR

Laptop se:

```bash
scp target/vendoryx-backend.jar user@YOUR_VPS_IP:/tmp/
```

VPS pe:

```bash
sudo mv /tmp/vendoryx-backend.jar /opt/vickyvirsa/backend/
sudo chown -R www-data:www-data /opt/vickyvirsa/backend
```

## 5) systemd service

```bash
sudo cp deploy/vickyvirsa-backend.service /etc/systemd/system/
# (ya scp karke)
sudo systemctl daemon-reload
sudo systemctl enable --now vickyvirsa-backend
sudo systemctl status vickyvirsa-backend
journalctl -u vickyvirsa-backend -f
```

## 6) Nginx (HTTPS) reverse proxy

Example `location` for API host (e.g. `api.vickyvirsa.com` ya same domain `/api`):

```nginx
server {
    listen 443 ssl http2;
    server_name api.vickyvirsa.com;

    # ssl_certificate ...;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

Frontend Angular/Pages ko API base URL isi live host pe set karo.

## 7) Smoke test

```bash
curl -s https://api.vickyvirsa.com/api/health
curl -s https://api.vickyvirsa.com/api/categories
curl -s "https://api.vickyvirsa.com/api/products?page=1&size=5"
```

## Update (naya code)

```bash
mvn clean package -DskipTests
scp target/vendoryx-backend.jar user@VPS:/tmp/
# on VPS:
sudo systemctl stop vickyvirsa-backend
sudo mv /tmp/vendoryx-backend.jar /opt/vickyvirsa/backend/
sudo systemctl start vickyvirsa-backend
```

## Notes

- `.env` file VPS pe **mat** copy karo git se; `/etc/vickyvirsa/backend.env` use karo.
- Laptop DEV: `.env` mein DEV block uncomment; LIVE comment.
- Neon free/scale limits: pool size app mein ~10 hai — theek hai.
