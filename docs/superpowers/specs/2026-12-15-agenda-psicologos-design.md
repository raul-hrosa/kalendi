# Agenda para psicólogos: desenho do produto

**Data:** 2026-12-15
**Status:** aguardando aprovação
**Abordagem escolhida:** adaptar este repositório (cada psicólogo é uma empresa/tenant)

## 1. Intenção

Transformar o RHROSA Automation em um sistema de agenda para psicólogos autônomos, vendido por assinatura barata. A ideia de vender automações de WhatsApp para qualquer negócio foi trocada por um produto vertical, mais simples de vender e de operar.

Dois planos:

| Plano | Preço | Conteúdo |
|---|---|---|
| Básico | R$ 19,90/mês | Cadastro de pacientes, agenda, sessões recorrentes, link público de agendamento, área do paciente por e-mail, controle de pagamento da sessão, Google Meet |
| Completo | R$ 49,90/mês | Tudo do Básico, mais avisos e agendamento por WhatsApp |

Os valores são uma hipótese a validar com psicólogos; o preço fica configurável.

## 2. Objetivos, não objetivos e anti-objetivos

**Objetivos**
- Um psicólogo se cadastra sozinho, paga e começa a usar no mesmo dia.
- O paciente pede horário por um link público, sem login.
- O psicólogo mantém séries semanais e ajusta cada sessão individualmente.
- Custo de infraestrutura baixo o bastante para fechar a R$ 19,90 (droplet de 1 GB no início).

**Não objetivos (por enquanto)**
- Anamnese, prontuário e anotações clínicas.
- Cobrar o paciente (só registrar se a sessão foi paga).
- Mais de um profissional por conta (agenda única por psicólogo).
- Paciente cancelar ou remarcar sozinho.
- Login com senha para o paciente.
- Aplicativo móvel nativo.

**Anti-objetivos (seria fracasso mesmo que funcione)**
- Expor a terceiros quem é paciente de quem, ou o horário de terapia de alguém.
- Pedir ou guardar o motivo da consulta.
- Um plano básico cujo custo variável passe de uns poucos reais por usuário (por isso o WhatsApp fica no plano superior).

## 3. Restrições

- Servidor de 1 GB de RAM (Postgres, API e web na mesma máquina). Não ligar o que o produto não usa. Planejar 2 GB perto de 30 a 50 assinantes.
- Dados de paciente são dado pessoal sensível (LGPD). O psicólogo é controlador, a RHROSA é operadora.
- Sem filas assíncronas no início (decisão herdada da spec 14.8). Avisos e extensão de séries são resolvidos no momento do acesso ou por uma tarefa agendada simples.
- Aprovação do Google para o escopo do Agenda leva tempo e é incerta, então o Meet automático não pode bloquear o lançamento.

## 4. Abordagens consideradas

1. **Adaptar este repositório (escolhida).** Reaproveita autenticação, isolamento por conta, motor de disponibilidade, proteção contra horário duplicado e o canal WhatsApp, que é o plano de R$ 49,90. Custo: carrega código que o plano básico não usa; mitigado desligando módulos.
2. **Novo repositório enxuto.** Mais limpo, mas refaz a base multiempresa e os testes e reimporta o WhatsApp depois. Descartada pelo prazo.
3. **Segundo aplicativo ao lado, compartilhando banco e contratos.** Separa os produtos, mas dobra a manutenção num servidor pequeno. Descartada.

## 5. Como o produto funciona

### 5.1 Cadastro e assinatura
- Cadastro self-service: nome, e-mail e senha. O e-mail é verificado por link.
- Cria `User` e `Tenant` pelo `provisionTenant` já existente, com um novo modelo de ramo `PSYCHOLOGIST` (serviço padrão "Sessão", horário de segunda a sexta, módulos de agendamento ligados e FAQ desligado).
- Teste grátis de 14 dias; depois, cobrança recorrente por gateway de pagamento. Inadimplência leva a `SUSPENDED` (status que já existe), sem apagar dados.
- O psicólogo escolhe o endereço público (`slug`) e o confere antes de publicar.

### 5.2 Agenda do psicólogo
- Cadastro de pacientes: nome, telefone, e-mail, observação administrativa curta (não clínica).
- Visão por dia e por semana, com status da sessão: agendada, realizada, faltou, cancelada, pendente.
- Em cada sessão: modalidade (presencial ou online), link do Meet, valor e se foi paga.
- Criação manual de sessão avulsa ou de série.

### 5.3 Séries e exceções
- **Série:** o psicólogo define paciente, dia da semana, horário, modalidade e data final (ou número de sessões).
- **Cada sessão é uma linha própria** vinculada à série. Assim ele pode remarcar, cancelar só uma data ("não acontecerá, feriado") ou encerrar a série, sem afetar as outras.
- Cancelar uma sessão libera o horário e guarda o motivo (por exemplo, feriado); a série segue no ciclo seguinte.
- Encerrar a série cancela as sessões futuras que ainda não aconteceram.
- Mudanças relevantes geram e-mail ao paciente (plano básico) ou WhatsApp (plano completo).

### 5.4 Link público
- Endereço por psicólogo, por exemplo `/agenda/<slug>`.
- Mostra só horários livres, respeitando horário de funcionamento, duração, antecedência mínima e janela de dias (o motor de disponibilidade atual).
- O paciente informa nome, telefone e e-mail. **Não há campo de motivo nem texto livre.**
- O pedido nasce **pendente** e o horário fica reservado. O psicólogo aprova ou recusa em um clique, e o paciente recebe e-mail com o resultado (e o link do Meet, se online).
- Sessão pública é sempre avulsa. A recorrência é criada pelo psicólogo depois.
- A resposta ao pedido é sempre a mesma, exista ou não um paciente com aquele telefone: ninguém descobre quem é paciente digitando um número.
- Proteção contra abuso: limite de pedidos por IP e por psicólogo, campo isca e expiração do pedido pendente (por exemplo, 48 horas) para não bloquear horário indefinidamente.

### 5.5 Área do paciente
- Sem senha. O paciente informa o e-mail e recebe um link de acesso de curta duração.
- Mostra apenas a(s) próxima(s) sessão(ões) com aquele psicólogo, incluindo as da série e o link do Meet.
- Acesso por psicólogo: não existe conta única que reúna vários psicólogos.
- Somente leitura. Cancelar e remarcar continuam com o psicólogo.
- A resposta ao pedido de link é igual exista ou não o e-mail, para não revelar quem é paciente.

### 5.6 Google Meet
- Entrega 1 e 2: campo para o psicólogo colar o link da sessão online.
- Entrega 3: conexão da conta Google (OAuth) e criação do evento com link do Meet ao confirmar uma sessão online. Título do evento neutro, sem motivo. Se a conexão cair, o painel avisa e volta ao campo manual.

### 5.7 WhatsApp (plano completo)
- Reaproveita o canal WhatsApp existente, o registro de consumo e a janela de 24h.
- Lembretes e confirmação por templates, com franquia de mensagens por mês e controle do excedente.
- Texto dos templates sem expor motivo nem dados clínicos.
- Decisão em aberto: número próprio de cada psicólogo (Embedded Signup, exige ser Tech Provider na Meta) ou número compartilhado da plataforma. Ver seção 9.

## 6. Mudanças no banco e no código

**Reaproveitado:** `Tenant`, `TenantSettings`, `User`, `TenantMembership`, `Contact` (paciente), `Service` (a sessão), `Appointment`, o motor de disponibilidade (`packages/engine`), o isolamento por tenant e o canal WhatsApp.

**Novo:**
- `AppointmentSeries` (regra da série) e `Appointment.seriesId`, `Appointment.modality`, `Appointment.meetUrl`, `Appointment.paid`, `Appointment.cancelReason`.
- Novos valores de `AppointmentStatus`: `PENDING` e `DECLINED`; nova `AppointmentSource`: `PUBLIC_LINK`.
- **A exclusion constraint atual só ignora `CANCELLED`.** `PENDING` deve bloquear o horário (já bloqueia, o que é o desejado), mas `DECLINED` e pedido expirado precisam sair da regra, então a constraint tem de ser recriada em migração.
- Tabela de acesso do paciente (token de link, expiração, uso) e tabela de pedido de verificação de e-mail do psicólogo.
- Assinatura: campos de gateway no `TenantPlan` (ou tabela própria), com o plano mapeado nos já existentes `ESSENTIAL` e `PROFESSIONAL`.
- Envio de e-mail transacional (provedor a escolher).
- Endpoints públicos: disponibilidade, pedido de sessão, pedido de link de acesso, leitura da área do paciente.
- Telas: cadastro, assinatura, pedidos pendentes, séries, link público e área do paciente.

**Desligar ou esconder (não apagar agora):** console de operação, simulador, módulo de FAQ, modelos de clínica e salão, menu do bot. O plano completo religa o canal WhatsApp.

## 7. Entregas

1. Cadastro, assinatura, pacientes, agenda, séries com exceções, pedidos pendentes e controle de pagamento da sessão.
2. Link público, e-mail transacional e área do paciente por link.
3. Google Meet automático.
4. WhatsApp no plano completo, com franquia e medição.

Cada entrega pode ir ao ar sozinha. O preço do plano básico só se justifica depois da entrega 2.

**Situação:** a entrega 1 está pronta. A entrega 2 está pronta (branch `feature/agenda-psicologos`), exceto o que ficou de fora de propósito: e-mail ao paciente quando o psicólogo remarca ou cancela (5.3; o paciente vê a mudança na área dele), edição do endereço público (`slug`) e exportar ou apagar dados do paciente (LGPD, seção 8). Plano: `docs/superpowers/plans/2026-12-15-agenda-psicologos-entrega-2.md`.

A entrega 3 (Google Meet automático) está pronta (branch `feature/meet-automatico`), testada contra um Google simulado. A validação com a conta Google real e a verificação do app pelo Google dependem do dono. Desenho: `docs/superpowers/specs/2026-12-15-meet-automatico-design.md`; plano: `docs/superpowers/plans/2026-12-15-agenda-psicologos-entrega-3.md`.

## 8. LGPD e segurança

**Situação (entrega 5, branch `feature/lgpd-seguranca`):** pronto o exportar e o apagar (anonimizar) paciente, o e-mail ao remarcar e cancelar, o limite de tentativas de login, `TRUST_PROXY_HOPS`, os cabeçalhos de segurança, o fim das sessões ao sair e ao redefinir a senha, a documentação desligável, a recuperação de senha, a recusa de `Origin` estranho e a validação de segredos em produção. Dependem de você: contrato e política de privacidade (revisão jurídica), backup fora do servidor, e configurar `TRUST_PROXY_HOPS` e `DOCS_ENABLED` na produção. Detalhes no README, seção "Segurança e LGPD". Desenho: `docs/superpowers/specs/2026-12-15-lgpd-seguranca-design.md`.

- Contrato e política de privacidade com papéis claros; revisão jurídica antes do primeiro cliente pago.
- Minimização: nome, telefone, e-mail, horário. Nada de motivo ou queixa.
- Exportar e apagar os dados de um paciente a pedido do psicólogo.
- Tokens de link de acesso com validade curta, uso único e armazenados com hash.
- Backup fora do servidor desde o início, pois Postgres e aplicação dividem a máquina.
- Mensagens e e-mails com texto neutro, sem nome do profissional em destaque nem motivo.

## 9. Decisões em aberto (do builder ou suas)

- **Número do WhatsApp:** próprio de cada psicólogo ou compartilhado (afeta custo, prazo e confiança). Validar nas entrevistas com psicólogos; só bloqueia a entrega 4.
- **Gateway de pagamento:** não escolhido (Asaas, Mercado Pago ou similar).
- **Provedor de e-mail:** não escolhido.
- **Preço final** e o limite de mensagens do plano completo.

## 10. Escolhas assumidas pelo desenho (marque se discordar)

- Cada sessão da série é uma linha materializada; a série é estendida quando o psicólogo abre a agenda, sem tarefa em segundo plano no início.
- Pedido pendente expira em 48 horas.
- Link de acesso do paciente vale 15 minutos e a sessão aberta, 30 dias.
- O paciente do link público nunca sobrescreve o nome de um cadastro existente.
- Gateway de pagamento e e-mail são escolhidos na implementação, por custo e facilidade, e registrados no plano.

## Pagamento das sessões (decisão de 2026-12-16)

- **Regra por configuração:** a empresa define o padrão ("paga na sessão" ou "paga depois", padrão "paga depois") e cada paciente pode sobrepor (nulo = usar o padrão). Com "paga na sessão", marcar a sessão como realizada já a marca como paga. "paid" enviado na mesma chamada vence a regra, e desfazer um pagamento não o refaz sozinho.
- **Baixa manual continua:** quem dá a baixa é registrado em `paid_via` (`MANUAL` ou `RULE`) com `paid_at`.
- **Cobrança automática (Pix, boleto) fica para um módulo à parte.** O terreno: toda baixa passa por `paymentChange` (apps/api/src/panel/appointments/payment-change.ts), e `PaymentOrigin` ganha valores novos (por exemplo `PIX`) por migração. O módulo futuro cuida da conta de recebimento do psicólogo, da cobrança e do webhook de confirmação, e chama o mesmo ponto de baixa. Não faz parte do plano de R$ 19,90.
