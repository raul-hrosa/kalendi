# Desenho: LGPD, e-mail de remarcação e reforço de segurança

Entrega 5 do produto "Agenda para psicólogos" (entregas 1 a 3 já prontas; a 4, WhatsApp, fica para depois).
Parte do item "antes do primeiro cliente pago" da seção 8 do desenho principal
(`2026-12-15-agenda-psicologos-design.md`).

## 1. Intenção

Fechar o que impede cobrar o primeiro psicólogo: o sistema guarda dados de saúde (quem faz terapia, quando e
com quem), então precisa (a) permitir exportar e apagar os dados de um paciente, (b) avisar o paciente quando a
sessão muda e (c) resistir ao que a internet faz com qualquer login exposto.

**Papéis (LGPD):** o psicólogo é o controlador dos dados dos pacientes; a RHROSA é operadora. Por isso o pedido
do paciente (acesso, apagamento) chega ao psicólogo, que o executa pelo painel. Não há tela de autoatendimento
de apagamento para o paciente.

## 2. Objetivos, não-objetivos, anti-objetivos

**Objetivos**
- Exportar os dados de um paciente em um arquivo legível.
- Apagar (anonimizar) um paciente sem quebrar o financeiro e os indicadores do psicólogo.
- E-mail ao paciente quando o psicólogo remarca ou cancela uma sessão.
- Fechar as seis lacunas de segurança encontradas (seção 5), mais a defesa em profundidade da seção 5.7.

**Não-objetivos (ficam para depois, registrados)**
- Encerrar a conta do psicólogo e apagar os dados dele.
- Autenticação em dois fatores.
- Limite de taxa compartilhado entre várias instâncias (hoje há uma só, em memória).
- CSP com `script-src` estrito por nonce no Next.js.
- Teste de invasão por terceiros, política de backup e retenção.
- Contrato e política de privacidade: texto jurídico, com revisão de advogado (não é código).

**Anti-objetivos**
- Apagar um paciente não pode alterar o valor recebido nem a contagem de sessões realizadas do psicólogo.
- Nenhuma resposta pública pode revelar se um e-mail ou telefone é de paciente ou de usuário.
- A recuperação de senha não pode servir para descobrir quais e-mails têm conta.

## 3. Abordagens consideradas para "apagar paciente"

1. **Anonimizar (escolhida pelo dono).** Nome, telefone e e-mail somem; as sessões ficam como "Paciente
   removido". O financeiro e os gráficos continuam corretos, e a pessoa deixa de ser identificável.
2. **Apagar tudo, inclusive as sessões.** Radical; altera o financeiro e pode conflitar com dever de guarda de
   registros fiscais.
3. **Marcar como removido e esconder, sem apagar.** Não atende à LGPD: os dados continuam no banco.

## 4. LGPD e e-mail

### 4.1 Exportar (psicólogo, por paciente)
- `GET /contacts/:id/export` devolve JSON com: cadastro (nome, telefone, e-mail, regra de pagamento), todas as
  sessões (data, status, modalidade, pago, observações, motivo de cancelamento) e os atendimentos recorrentes.
  Cabeçalho `Content-Disposition: attachment`. Papel ADMIN ou AGENT da empresa; outra empresa responde 404.
- Registra `contact.exported` na auditoria (só o id do paciente, nunca o conteúdo).
- Botão "Exportar dados" na ficha do paciente.

### 4.2 Apagar = anonimizar (psicólogo, por paciente)
`POST /contacts/:id/erase` com confirmação digitada no painel. Só ADMIN. Numa transação:
- Contato: `name = "Paciente removido"`, `phone = "removido:<id>"` (mantém a unicidade), `email = null`,
  `paymentRule = null`, nova coluna `erasedAt = agora`.
- Sessões do paciente: `notes = null`. Sessões futuras `CONFIRMED` ou `PENDING` viram canceladas (motivo
  neutro "Paciente removido") e os eventos do Google Agenda delas são apagados. Atendimentos recorrentes dele
  são encerrados.
- Apagados de vez: conversas e mensagens do paciente (conteúdo de WhatsApp, quando existir) e os links de acesso
  da área do paciente ligados ao e-mail antigo naquela empresa.
- Mantidos: valor, status e pagamento das sessões, para o financeiro e os indicadores.
- Auditoria `contact.erased` com o id do paciente e a contagem do que foi tocado, sem dado pessoal.
- Paciente apagado some da lista de pacientes, da busca e do e-mail do link público; as sessões antigas
  aparecem como "Paciente removido". Um novo pedido pelo link público com o mesmo telefone cria um cadastro novo.
- Irreversível; o painel avisa e exige a confirmação.

### 4.3 E-mail ao paciente ao remarcar e cancelar
- Remarcar: "Sua sessão foi remarcada para <data e hora>", com o link do Meet se for online.
- Cancelar (uma sessão): "Sua sessão de <data e hora> foi cancelada." Nunca leva o motivo.
- Enviados ao e-mail do cadastro, se houver. Falha de envio nunca desfaz a ação. Encerrar um atendimento
  recorrente inteiro e as anonimizações **não** disparam e-mail (evita enxurrada).

## 5. Segurança

Cada item é uma mudança pequena e testável.

1. **Limite de tentativas no login.** Por IP e por e-mail+IP, com janela deslizante; excedente responde `429` com
   `Retry-After` e mensagem neutra. Não há bloqueio permanente da conta (evita que alguém trave o login de
   outra pessoa). Registro de auditoria de falhas em excesso. Mesmo limite para recuperação de senha.
2. **`trust proxy` configurável.** Variável `TRUST_PROXY_HOPS` (padrão 0). Em produção atrás do proxy, vale 1 e
   `req.ip` passa a ser o do cliente real; sem isso, todos os limites por IP dividem um balde só. O valor não
   confia em cabeçalho forjado além do número de saltos configurado.
3. **Cabeçalhos de segurança.** API: `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`,
   `Referrer-Policy: no-referrer`, `Cache-Control: no-store` (respostas têm dado de paciente), HSTS em
   produção, `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` nas rotas que não são a
   documentação. Web (Next): `X-Frame-Options`, `nosniff`, `Referrer-Policy: strict-origin-when-cross-origin`
   (o link de acesso do paciente vai na URL), `Permissions-Policy` fechada, HSTS em produção e CSP só com
   `frame-ancestors 'none'; base-uri 'self'; form-action 'self'; object-src 'none'` (sem `script-src`
   estrito, ver não-objetivos). Sem dependência nova: middleware próprio.
4. **Sair invalida a sessão.** Nova coluna `User.sessionsValidFrom`. O guard, que já lê o usuário a cada
   requisição, rejeita token emitido (`iat`) antes dela. Sair, trocar a senha e redefinir a senha avançam o
   valor. O logout passa a ler o cookie para saber quem sai.
5. **Documentação da API (`/api/docs`) desligada em produção.** Variável `DOCS_ENABLED` (padrão: ligada fora
   de produção).
6. **Recuperação de senha pelo próprio usuário.** `POST /auth/forgot-password` (público, limitado, sempre
   `200` com a mesma resposta). Se o e-mail existir e a conta estiver ativa, envia e-mail com link de uso único e
   curta duração para a tela de definir senha que já existe (convite do tipo redefinição), reaproveitando o
   token já guardado só como hash. Concluir a redefinição avança `sessionsValidFrom`.
7. **Defesa em profundidade.**
   - **Origem:** requisições que mudam estado (`POST`, `PATCH`, `PUT`, `DELETE`) com cabeçalho `Origin`
     diferente de `WEB_ORIGIN` são recusadas com `403`. Sem `Origin` (chamadas de servidor, webhooks, testes) passam.
     Rotas de webhook (WhatsApp, Asaas) ficam de fora, pois se autenticam por assinatura ou token próprio.
   - **Segredos na partida:** em produção, a API não sobe com `JWT_SECRET` curto (< 32 caracteres) nem com
     `GOOGLE_*` definidos sem `CHANNEL_SECRETS_KEY`.
   - **Registro de falhas:** nenhuma senha, token ou e-mail de paciente nos logs; revisar o que já é registrado.

## 6. Decisões tomadas por mim (para conferência)

- Apagar exige papel ADMIN; exportar aceita ADMIN e AGENT.
- Sessões futuras de um paciente apagado são **canceladas** em vez de apagadas, para o horário voltar a ficar
  livre e o evento do Google sair.
- A coluna é `erasedAt` no contato, sem tabela nova.
- Limites de login iniciais: 10 tentativas por IP e 5 por e-mail+IP, a cada 15 minutos. Fáceis de ajustar.
- O HSTS só liga em produção, para não atrapalhar o desenvolvimento em HTTP.
- O link de redefinição vale 1 hora (valor já usado nas constantes de redefinição, se existir; senão 1 hora).

## 7. Riscos e o que o construtor deve provar com teste

- Anonimizar nunca altera valor recebido, sessões realizadas nem indicadores (teste de antes e depois).
- Exportar e apagar respeitam o isolamento: paciente de outra empresa responde 404 e nada muda.
- Apagar com sessão futura online remove o evento do Google (usar o Google simulado) e libera o horário.
- A resposta do `forgot-password` é idêntica (corpo, status e tempo aproximado) com e sem conta.
- Token emitido antes de sair, de trocar a senha ou de redefinir deixa de valer; o novo vale.
- Com `TRUST_PROXY_HOPS=1`, um `X-Forwarded-For` forjado a mais não muda o IP usado no limite.
- `Origin` estranho recusa mutação, mas webhooks e o login pela web continuam funcionando.

## 8. Entregas (cada uma publicável sozinha)

1. **Segurança:** itens 5.1 a 5.7.
2. **LGPD:** exportar e apagar paciente.
3. **E-mail de remarcação e cancelamento.**

## 9. O que depende do dono

- Revisão jurídica do contrato e da política de privacidade (nome e papéis em 1).
- Definir o prazo de guarda dos registros financeiros com o contador, se quiser mudar a regra de manter o valor
  das sessões após a anonimização.
- Em produção: configurar `TRUST_PROXY_HOPS=1` e `DOCS_ENABLED=false` no servidor.
