# Google Meet automático (entrega 3): desenho

Complementa a seção 5.6 de `2026-12-15-agenda-psicologos-design.md`. Decisão do dono do produto: **um evento do Google Agenda por sessão**, cada um com o seu link do Meet.

## 1. Objetivo e fora de escopo

**Objetivo.** O psicólogo conecta a conta Google uma vez. Toda sessão **online e confirmada** ganha um evento na agenda Google dele, com link do Meet, sem ele colar nada. O link aparece na agenda, no e-mail de aprovação e na área do paciente, como já acontece com o link manual.

**Fora de escopo (decisões):**
- Convidar o paciente pelo Google (ele recebe o link pelo nosso e-mail; evita um segundo e-mail e expor o endereço dele ao Google).
- Ler a agenda Google do psicólogo para bloquear horários (sincronização nos dois sentidos).
- Outros provedores (Zoom, Teams).
- Qualquer dado do paciente no evento.

## 2. Comportamento

- **Conexão** (Configurações, card "Google Meet"): botão "Conectar conta Google" → tela de consentimento do Google → volta ao painel com a conta conectada (mostra o e-mail Google). Botão "Desconectar".
- **Quando um evento é criado**, depois que a gravação no banco termina e só se: a sessão é `ONLINE`, está `CONFIRMED`, a conta está conectada e a sessão **ainda não tem link** (o link colado à mão sempre vence e nunca é sobrescrito).
  - aprovar um pedido do link público (o link já vai no e-mail de aprovação; a criação do evento acontece antes de enviar o e-mail);
  - criar uma sessão avulsa ou um atendimento recorrente online;
  - voltar uma sessão para `CONFIRMED`.
- **Quando o evento muda:** remarcar atualiza o horário do evento. "Não acontecerá" (cancelar) apaga o evento e limpa o link. Mudar a sessão para presencial apaga o evento e limpa o link. Realizada e falta não mexem no evento.
- **Evento:** na agenda principal do psicólogo, título neutro **"Sessão"**, sem descrição, sem convidados, fuso da empresa.
- **Atendimento recorrente grande** (até 52 sessões): os eventos são criados em segundo plano, 3 por vez, sem segurar a resposta da criação. O que falhar ou ficar pendente é completado quando o psicólogo abre a agenda (até 10 sessões da semana vista) e, ao conectar a conta, para as sessões futuras que já existiam.
- **Falhas:** nunca desfazem a ação do psicólogo. Sem link, o painel mostra o campo manual de sempre e um botão "Gerar link do Meet" na sessão (tenta de novo). Se o Google recusar a renovação (`invalid_grant`: o psicólogo revogou o acesso), a conexão passa a `BROKEN`, o card mostra "Reconectar" e as sessões novas ficam sem link até lá.
- **Desconectar:** revoga o acesso no Google e apaga a conexão. Eventos e links já criados continuam como estão.

## 3. Modelo de dados

- `GoogleConnection` (escopo da empresa, uma por empresa): `tenantId` único, `googleEmail`, `refreshTokenSealed` (cifrado), `status` (`CONNECTED` | `BROKEN`), `connectedAt`, `updatedAt`.
- `Appointment.googleEventId String?` (só eventos criados por nós).
- A cifra reutiliza `encryptSecret`/`decryptSecret` com `CHANNEL_SECRETS_KEY`. O token de acesso nunca é gravado; é obtido do refresh token quando preciso e guardado em memória por poucos minutos.

## 4. Peças da API

- **Porta `GoogleCalendar`** (`createMeetEvent`, `moveEvent`, `deleteEvent`, `exchangeCode`, `revoke`), com implementação HTTP sobre `fetch` (sem a biblioteca oficial, para não pesar no servidor de 1 GB) e uma versão falsa nos testes.
- **`MeetService`:** `ensureLink(appointmentId)`, `ensureMany(ids)` (concorrência 3), `onMoved`, `onCancelled`, `backfill(range)`. Os serviços de sessão chamam esses pontos depois do commit, como já fazem com o e-mail.
- **Rotas:** `GET /integrations/google/status`, `POST /integrations/google/connect` (devolve a URL do Google), `GET /integrations/google/callback`, `DELETE /integrations/google`, `POST /appointments/:id/meet` (gerar link).
- **Segurança do retorno do Google:** o parâmetro `state` é assinado, de uso único e válido por 10 minutos, e carrega empresa e usuário. Só um administrador da empresa conecta. O escopo pedido é só `calendar.events` (o menor que cria eventos); mais `openid email` para mostrar a conta.
- **Configuração:** `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI`. Sem elas, o card mostra "Indisponível nesta instalação" e nada muda.

## 5. Telas

- Configurações: card "Google Meet" com os estados *Indisponível*, *Não conectado*, *Conectado como ...*, *Precisa reconectar*.
- Painel da sessão online: se não há link e a conta está conectada, botão "Gerar link do Meet"; o campo manual continua.

## 6. Riscos e pontos em aberto

- **Verificação do app pelo Google.** O escopo é "sensível". Sem a verificação, o consentimento mostra o aviso "app não verificado" e vale para até 100 contas de teste. Não bloqueia o lançamento (o campo manual continua), mas o dono precisa criar o projeto no Google Cloud, a tela de consentimento e as credenciais, e iniciar a verificação cedo. Eu construo e testo tudo contra a versão falsa; a validação com a conta real é do dono.
- **Cota do Google:** 52 eventos de uma vez ficam dentro dos limites do Agenda, e a concorrência baixa evita erro por excesso de pedidos; se o Google responder "limite", a sessão fica sem link e entra no preenchimento posterior.
- **Evento apagado à mão no Google:** ao remarcar ou cancelar, a resposta "não encontrado" é tratada como já apagado; o link some da sessão e pode ser gerado de novo.

## 7. O que fica para quem implementa

Nomes dos arquivos, formato exato do `state`, política de renovação do token em memória e textos das mensagens.
