# Deploy na DigitalOcean (API e frontend)

Tudo roda num Droplet com Docker Compose: **Postgres + API + frontend + Caddy** (o Caddy cuida do HTTPS).
O frontend fica em `app.visaopsi.com.br` e a API em `api.visaopsi.com.br`, os dois apontando (registro **A**)
para o IP do Droplet. A Vercel fica só com a landing page, em `visaopsi.com.br`.

Arquivos: `apps/api-java/Dockerfile`, `deploy/docker-compose.yml`, `deploy/Caddyfile`, `deploy/.env.example`.

## 1. Droplet

- Ubuntu 24.04 LTS, **2 GB de RAM no mínimo** (1 GB aperta com o Java e o Postgres juntos).
- Autenticação por **chave SSH** (sem senha de root).
- Ative o **Firewall** da DigitalOcean (Networking → Firewalls): entrada só nas portas 22, 80 e 443.
- Ative os **Backups** do Droplet (semanais) se quiser uma rede de segurança, além do `pg_dump` do passo 7.

## 2. DNS (Registro.br)

Crie o registro do tipo **A**: nome `api`, valor o **IP do Droplet**. O Caddy só consegue o certificado HTTPS depois
que esse registro propagar. Confira com `nslookup api.visaopsi.com.br`.

## 3. Preparar o servidor

```bash
ssh root@IP_DO_DROPLET
apt update && apt -y upgrade
curl -fsSL https://get.docker.com | sh          # instala o Docker e o plugin do Compose
adduser --disabled-password --gecos "" deploy && usermod -aG docker deploy
rsync --archive --chown=deploy:deploy ~/.ssh /home/deploy   # mesma chave SSH para o usuário deploy
```

Daqui em diante entre como `deploy` (`ssh deploy@IP_DO_DROPLET`).

## 4. Código

```bash
git clone <URL_DO_SEU_REPOSITORIO> automatiza
cd automatiza/deploy
```

(Repositório privado: use uma *deploy key* só de leitura.)

## 5. Configuração

```bash
cp .env.example .env
chmod 600 .env
nano .env
```

Preencha, gerando cada segredo no próprio servidor:

| Variável | Como gerar / valor |
|---|---|
| `POSTGRES_PASSWORD` | `openssl rand -hex 24` (só letras e números) |
| `JWT_SECRET` | `openssl rand -hex 32` |
| `WEB_ORIGIN` | `https://app.visaopsi.com.br` |
| `PLATFORM_ADMIN_*` | e-mail, nome e senha do primeiro administrador da plataforma |
| `RESEND_API_KEY`, `MAIL_FROM` | chave do Resend e remetente (o domínio precisa estar verificado lá) |
| `PARTNER_NOTIFY_EMAIL` | quem recebe o aviso de novo pedido de parceria da landing (opcional; sem ela vai para `PLATFORM_ADMIN_EMAIL`) |
| `PARTNER_API_KEY` | segredo da landing page (`openssl rand -hex 32`); a landing o envia no cabeçalho `X-Partner-Key`. Sem ele o endpoint de pedidos de parceria recusa todo mundo |
| `ASAAS_*` | só quando for ligar a cobrança |

A API **não sobe** com segredo fraco ou igual entre si, e isso é proposital.

## 6. Subir

```bash
docker compose up -d --build
docker compose logs -f api        # espere o "Started AutomationApplication"
curl https://api.visaopsi.com.br/api/v1/health
# {"status":"ok","database":"ok"}
```

O Flyway aplica as migrations sozinho na primeira subida. O usuário `PLATFORM_ADMIN_EMAIL` é criado na subida e é o
seu login no console (`/platform`). Depois do primeiro acesso, tire `PLATFORM_ADMIN_PASSWORD` do `.env`.

## 7. Backup do banco

```bash
mkdir -p ~/backups
# crontab -e   (todo dia às 3h, guarda 14 dias)
0 3 * * * cd ~/automatiza/deploy && docker compose exec -T postgres pg_dump -U rhrosa rhrosa_java | gzip > ~/backups/rhrosa_$(date +\%F).sql.gz && find ~/backups -mtime +14 -delete
```

Copie os arquivos para fora do servidor de vez em quando (um Space da DigitalOcean serve). Um backup que só existe no
mesmo Droplet some junto com ele.

Restaurar: `gunzip -c arquivo.sql.gz | docker compose exec -T postgres psql -U rhrosa rhrosa_java`.

## 8. Frontend (no mesmo Droplet)

O serviço `web` do compose roda o Next.js (`apps/web/Dockerfile`) e o Caddy o serve em `app.visaopsi.com.br`.
O endereço da API (`NEXT_PUBLIC_API_URL`) é gravado **na imagem, na hora do build**: se mudar, reconstrua.

```bash
docker build -f apps/web/Dockerfile --build-arg NEXT_PUBLIC_API_URL=https://api.visaopsi.com.br/api/v1 -t visaopsi-web:prod .
docker save visaopsi-web:prod | gzip -1 | ssh root@IP_DO_SERVIDOR 'gunzip | docker load'
ssh root@IP_DO_SERVIDOR 'cd /opt/visaopsi/deploy && docker compose up -d --no-build'
```

DNS: dois registros **A**, `api` e `app`, com o IP do Droplet. Não mexa nos registros da raiz e do `www`.

## 9. Atualizar a versão

```bash
cd ~/automatiza && git pull
cd deploy && docker compose up -d --build
```

A API reinicia em poucos segundos. As migrations novas rodam na subida. **Faça um backup antes** de uma versão com
migration nova.

## Operação

- Logs: `docker compose logs --tail 200 api` (JSON, com `request_id`).
- Reiniciar: `docker compose restart api`.
- Espaço: `docker system prune -f` de vez em quando limpa imagens antigas.
- Webhook do Asaas: use `https://api.visaopsi.com.br/api/v1/...`.
- Não publique a porta do Postgres. Ele só existe na rede interna do Docker, e o Docker ignora o `ufw` para portas publicadas.

## Servidor pequeno (1 GB de RAM): enviar a imagem já compilada

Compilar o Java num Droplet de 1 GB não é viável. Compile no seu computador e envie a imagem:

```bash
docker build -t visaopsi-api:prod apps/api-java
docker save visaopsi-api:prod | gzip -1 | ssh root@IP_DO_SERVIDOR 'gunzip | docker load'
scp deploy/docker-compose.yml deploy/Caddyfile root@IP_DO_SERVIDOR:/opt/visaopsi/deploy/
ssh root@IP_DO_SERVIDOR 'cd /opt/visaopsi/deploy && docker compose up -d --no-build'
```

No `.env` do servidor, limite a memória da JVM para sobrar espaço ao Postgres (a API leva cerca de
1 minuto para subir nessa máquina):

```
JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=45 -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError
```

Mantenha pelo menos 2 GB de swap. Com 2 GB de RAM ou mais, nada disso é necessário.
