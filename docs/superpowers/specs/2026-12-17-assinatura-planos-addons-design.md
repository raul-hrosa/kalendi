# Assinatura com planos e complementos (add-ons) — desenho

Status: aguardando aprovação. Nada deste documento foi construído.

## Intenção
O dono da plataforma (Raul) cadastra planos e, em cada plano, escolhe quais complementos ele aceita. Hoje os dois
planos (Básico R$ 19,90, Completo R$ 49,90) são um enum fixo em Java, no banco e nos contratos TypeScript; criar
ou reprecificar um plano exige deploy. A assinatura também não tem troca de plano (ACTIVE devolve 409) e não guarda
o que foi contratado.

Recursos previstos, hoje inexistentes: mensagens de WhatsApp (quantidade) e sala de videochamada interna (liga/desliga).
**Nenhum plano limita nada hoje.** A base deve estar pronta para quando houver.

## Objetivos
- Planos, complementos e a ligação plano→complementos cadastrados pelo console, sem deploy.
- O preço contratado fica gravado na assinatura: reprecificar um plano não muda quem já assinou.
- Troca de plano e de complementos pela psicóloga, refletida no valor da assinatura no Asaas.
- Histórico de tudo que mudou na assinatura.
- Um único ponto de consulta no código: "esta empresa tem o recurso X?" / "qual a cota do recurso X?".

## Não objetivos
- Cobrança proporcional (pro rata), cupons, ciclo anual, mais de uma moeda.
- Aplicar limites ou bloquear recursos: nenhum recurso é bloqueado nesta entrega.
- Medir o consumo de mensagens de WhatsApp (entra junto com o canal, no futuro).
- Cancelar assinatura e tela "Cobranças" do console (propostos antes, ficam para depois).

## Abordagens consideradas
- **A. Catálogo no banco, recursos por chave no código (escolhida).** Planos e complementos são dados. Os recursos
  conhecidos (`WHATSAPP_MESSAGES` com cota, `VIDEO_ROOM` liga/desliga) são uma lista no código, porque cada um exige
  código para existir; o console escolhe quais cada plano/complemento libera. Criar plano ou complemento = só dado.
- B. Manter o enum e acrescentar colunas. Mais rápido, mas cada plano novo continua exigindo deploy e o complemento
  não tem onde morar. Descartada.
- C. Usar o Asaas como catálogo. Prende o domínio ao provedor e dificulta teste sem rede. Descartada.

## Modelo de dados (migration V19+)
- `plans(key text pk, name, monthly_price_cents, active, sort_order)`.
- `addons(key text pk, name, monthly_price_cents, active, sort_order)`.
- `plan_addons(plan_key, addon_key)`: complementos que o plano aceita.
- `plan_features(plan_key, feature_key, quota int null)` e `addon_features(addon_key, feature_key, quota int null)`:
  `quota` nulo para recurso liga/desliga; número para recurso com cota. Cotas somam entre plano e complementos.
- `subscription_items(id, tenant_id, kind PLAN|ADDON, item_key, price_cents, starts_at, ends_at null)`: uma linha por
  item contratado, com o preço da hora da compra. A mensalidade é a soma dos itens ativos.
- `subscription_events(id, tenant_id, type, data jsonb, created_at)`: histórico (criada, plano trocado, complemento
  incluído/removido, paga, atrasada, cancelada, cortesia).
- `subscriptions.plan_key` passa de enum do Postgres para texto com chave estrangeira para `plans`; o enum
  `SubscriptionPlanKey` deixa de ser usado (a migration não o apaga).
- Os dois planos atuais entram como linhas de `plans`, com os preços de hoje; cada assinatura existente ganha um item
  PLAN com o preço que paga hoje. Ninguém passa a pagar outro valor.

## Comportamento
- **Recursos:** `Entitlements` calcula, a partir dos itens ativos da empresa, o conjunto de recursos e as cotas.
  `has(tenant, feature)` e `quota(tenant, feature)` são a única API. Nenhum código existente passa a consultá-la agora.
- **Teste grátis e cortesia** mantêm o plano escolhido no cadastro (Básico) e os recursos dele.
- **Escolha na contratação:** um plano ativo e, opcionalmente, complementos que esse plano aceita. A API recusa
  complemento não aceito pelo plano, plano ou complemento inativo, e complemento repetido.
- **Quando vale (decisão minha):** upgrade e complemento incluído liberam na hora e entram no valor a partir da próxima
  cobrança; downgrade e complemento removido valem a partir do fim do período pago. O valor da assinatura no Asaas é
  atualizado pela API do Asaas só para cobranças futuras. Precisa ser confirmado na documentação do Asaas antes de
  implementar; se o Asaas não permitir, a troca vira "cancelar e criar uma nova" na próxima renovação.
- **Reprecificar:** editar o preço de um plano/complemento afeta só novas contratações.
- **Desativar** um plano ou complemento o esconde de novas contratações; quem já tem continua com ele.
- **Auditoria:** toda ação do console (criar/editar plano ou complemento, vincular) e toda troca da psicóloga grava
  evento no log de auditoria, além de `subscription_events`.

## Telas e API
- Console: Planos (lista, criar/editar, ativar/desativar, complementos aceitos, recursos liberados) e Complementos.
- Psicóloga, em `/painel/assinatura`: ver o plano e os complementos atuais, trocar o plano, incluir ou remover
  complementos, ver o novo total antes de confirmar.
- `GET /billing/catalog` devolve os planos ativos com seus complementos; os preços deixam de vir de
  `PSYCHOLOGIST_PLANS` em `packages/contracts`, que sai.

## Entrega em fatias (cada uma com TDD, `clean verify` verde e merge)
1. Catálogo: migration, entidades, API do console e telas de cadastro; plano atual passa a vir do catálogo.
2. Itens da assinatura e histórico: preço contratado, checkout a partir do catálogo, migração dos assinantes.
3. Troca de plano e de complementos: regras de vigência, atualização no Asaas, tela da psicóloga.
4. `Entitlements` e a associação de recursos a planos/complementos (sem aplicar limites).

## Deixado para quem construir
Nomes das colunas e dos endpoints, formato exato dos eventos, textos das telas.

## Riscos
- O Asaas nunca foi testado de verdade neste projeto (só um simulador). A atualização de valor e a regra de vigência
  precisam de um teste no sandbox do Asaas antes de cobrar clientes.
