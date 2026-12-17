-- Catálogo de planos e complementos, cadastrado pelo console. A chave é um texto curto e estável (BASIC, COMPLETE…).
CREATE TABLE "plans" (
    "key" TEXT NOT NULL,
    "name" TEXT NOT NULL,
    "description" TEXT,
    "monthly_price_cents" INTEGER NOT NULL,
    "active" BOOLEAN NOT NULL DEFAULT true,
    "sort_order" INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT "plans_pkey" PRIMARY KEY ("key"),
    CONSTRAINT "plans_price_check" CHECK ("monthly_price_cents" BETWEEN 0 AND 1000000)
);

CREATE TABLE "addons" (
    "key" TEXT NOT NULL,
    "name" TEXT NOT NULL,
    "description" TEXT,
    "monthly_price_cents" INTEGER NOT NULL,
    "active" BOOLEAN NOT NULL DEFAULT true,
    "sort_order" INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT "addons_pkey" PRIMARY KEY ("key"),
    CONSTRAINT "addons_price_check" CHECK ("monthly_price_cents" BETWEEN 0 AND 1000000)
);

-- Complementos que cada plano aceita.
CREATE TABLE "plan_addons" (
    "plan_key" TEXT NOT NULL,
    "addon_key" TEXT NOT NULL,

    CONSTRAINT "plan_addons_pkey" PRIMARY KEY ("plan_key", "addon_key"),
    CONSTRAINT "plan_addons_plan_fkey" FOREIGN KEY ("plan_key") REFERENCES "plans"("key") ON DELETE CASCADE,
    CONSTRAINT "plan_addons_addon_fkey" FOREIGN KEY ("addon_key") REFERENCES "addons"("key") ON DELETE CASCADE
);

-- Recursos que o plano ou o complemento libera: cota nula = liga/desliga.
CREATE TABLE "plan_features" (
    "plan_key" TEXT NOT NULL,
    "feature_key" TEXT NOT NULL,
    "quota" INTEGER,

    CONSTRAINT "plan_features_pkey" PRIMARY KEY ("plan_key", "feature_key"),
    CONSTRAINT "plan_features_plan_fkey" FOREIGN KEY ("plan_key") REFERENCES "plans"("key") ON DELETE CASCADE
);

CREATE TABLE "addon_features" (
    "addon_key" TEXT NOT NULL,
    "feature_key" TEXT NOT NULL,
    "quota" INTEGER,

    CONSTRAINT "addon_features_pkey" PRIMARY KEY ("addon_key", "feature_key"),
    CONSTRAINT "addon_features_addon_fkey" FOREIGN KEY ("addon_key") REFERENCES "addons"("key") ON DELETE CASCADE
);

-- Os dois planos de hoje. O Completo promete WhatsApp, que ainda não existe: nasce inativo ("Em breve").
INSERT INTO "plans" ("key", "name", "description", "monthly_price_cents", "active", "sort_order") VALUES
    ('BASIC', 'Básico',
     'Cadastro de pacientes, agenda semanal com recorrência e remarcação, controle de pagamento por sessão e link público para o paciente pedir horário.',
     1990, true, 1),
    ('COMPLETE', 'Completo',
     'Tudo do plano Básico, mais lembretes e avisos por WhatsApp com 300 mensagens por mês incluídas.',
     4990, false, 2);

INSERT INTO "plan_features" ("plan_key", "feature_key", "quota") VALUES ('COMPLETE', 'WHATSAPP_MESSAGES', 300);

-- A assinatura passa a apontar para o catálogo (e deixa de usar o enum fixo de dois valores).
ALTER TABLE "subscriptions" ALTER COLUMN "plan_key" DROP DEFAULT;
ALTER TABLE "subscriptions" ALTER COLUMN "plan_key" TYPE TEXT USING "plan_key"::TEXT;
ALTER TABLE "subscriptions" ALTER COLUMN "plan_key" SET DEFAULT 'BASIC';
ALTER TABLE "subscriptions" ADD CONSTRAINT "subscriptions_plan_key_fkey" FOREIGN KEY ("plan_key") REFERENCES "plans"("key");
