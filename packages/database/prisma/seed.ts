/**
 * Seed de desenvolvimento (docs/spec.md, seção 10).
 *
 * Cria a equipe RHROSA e duas empresas de ramos diferentes, para a demo e para
 * os testes de isolamento. Empresas que já existem são mantidas como estão.
 * Empresas sem conversas recebem o histórico de demonstração (src/demo.ts).
 */
import path from 'node:path';
import { hash } from '@node-rs/argon2';
import { config } from 'dotenv';
import type { BusinessType } from '@rhrosa/contracts';
import { createPrismaClient } from '../src/client.js';
import { resetDemoData } from '../src/demo.js';
import { ensureAutoFaq, provisionTenant } from '../src/provision.js';

config({ path: path.resolve(import.meta.dirname, '../../../.env'), quiet: true });

function requireEnv(name: string): string {
  const value = process.env[name];
  if (!value) throw new Error(`Defina ${name} no .env (veja .env.example)`);
  return value;
}

const prisma = createPrismaClient();

interface SeedTenant {
  name: string;
  slug: string;
  businessType: BusinessType;
  adminName: string;
  adminEmail: string;
}

const TENANTS: SeedTenant[] = [
  {
    name: 'Clínica Saúde',
    slug: 'clinica-saude',
    businessType: 'CLINIC',
    adminName: 'Administrador',
    adminEmail: 'admin@demo.local',
  },
  {
    name: 'Studio Bella',
    slug: 'studio-bella',
    businessType: 'SALON',
    adminName: 'Administradora Bella',
    adminEmail: 'admin@bella.local',
  },
  {
    name: 'Helena Souza Psicologia',
    slug: 'helena-souza',
    businessType: 'PSYCHOLOGIST',
    adminName: 'Helena Souza',
    adminEmail: 'helena@demo.local',
  },
];

async function upsertUser(email: string, name: string, password: string, platformAdmin = false) {
  const passwordHash = await hash(password);
  return prisma.user.upsert({
    where: { email },
    update: { name, passwordHash, platformRole: platformAdmin ? 'ADMIN' : null },
    create: { email, name, passwordHash, platformRole: platformAdmin ? 'ADMIN' : null },
  });
}

async function seedTenant(seed: SeedTenant, operatorId: string, adminPassword: string) {
  const admin = await upsertUser(seed.adminEmail, seed.adminName, adminPassword);

  const existing = await prisma.tenant.findUnique({ where: { slug: seed.slug } });
  if (existing) {
    const added = await prisma.$transaction((tx) => ensureAutoFaq(tx, existing.id));
    console.log(
      `• ${seed.name}: já existe, mantida${added ? ` (+${added} perguntas automáticas)` : ''}`,
    );
    return;
  }

  await prisma.$transaction(async (tx) => {
    const tenant = await provisionTenant(tx, {
      name: seed.name,
      slug: seed.slug,
      businessType: seed.businessType,
    });
    const tenantId = tenant.id;
    await tx.tenantMembership.createMany({
      data: [
        { tenantId, userId: admin.id, role: 'ADMIN' },
        { tenantId, userId: operatorId, role: 'ADMIN' },
      ],
    });
    if (seed.businessType === 'PSYCHOLOGIST') {
      // Demonstração com assinatura ativa: o painel abre sem faixa de teste nem modo somente leitura.
      await tx.subscription.create({
        data: { tenantId, status: 'ACTIVE', planKey: 'BASIC', trialEndsAt: new Date() },
      });
      await tx.user.update({ where: { id: admin.id }, data: { emailVerifiedAt: new Date() } });
    }
  });

  console.log(`• ${seed.name}: criada (${seed.adminEmail})`);
}

async function main() {
  const adminPassword = requireEnv('SEED_ADMIN_PASSWORD');
  const platformPassword = requireEnv('SEED_PLATFORM_PASSWORD');

  const operator = await upsertUser(
    'operador@demo.local',
    'Operador RHROSA',
    platformPassword,
    true,
  );
  console.log('• Equipe RHROSA: operador@demo.local');

  for (const tenant of TENANTS) {
    await seedTenant(tenant, operator.id, adminPassword);
    const row = await prisma.tenant.findUniqueOrThrow({ where: { slug: tenant.slug } });
    // O psicólogo não tem conversas: o histórico dele é de sessões.
    const hasHistory =
      tenant.businessType === 'PSYCHOLOGIST'
        ? (await prisma.appointment.count({ where: { tenantId: row.id } })) > 0
        : (await prisma.conversation.count({ where: { tenantId: row.id } })) > 0;
    if (!hasHistory) {
      const r = await prisma.$transaction((tx) => resetDemoData(tx, row.id), { timeout: 120_000 });
      console.log(`  histórico: ${r.conversations} conversas, ${r.appointments} agendamentos`);
    }
  }
  console.log('Seed concluído. Senhas em SEED_ADMIN_PASSWORD e SEED_PLATFORM_PASSWORD no .env.');
}

main()
  .catch((error: unknown) => {
    console.error(error);
    process.exitCode = 1;
  })
  .finally(() => prisma.$disconnect());
