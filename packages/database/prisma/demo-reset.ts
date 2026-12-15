/**
 * Restaura os dados de demonstração (spec 10): `pnpm demo:reset [slug ...]`.
 * Sem argumentos, restaura clinica-saude, studio-bella e helena-souza. Use antes de cada apresentação.
 */
import path from 'node:path';
import { config } from 'dotenv';
import { createPrismaClient } from '../src/client.js';
import { resetDemoData } from '../src/demo.js';

config({ path: path.resolve(import.meta.dirname, '../../../.env'), quiet: true });

const slugs = process.argv.slice(2).filter((a) => a !== '--');
const prisma = createPrismaClient();

try {
  for (const slug of slugs.length ? slugs : ['clinica-saude', 'studio-bella', 'helena-souza']) {
    const tenant = await prisma.tenant.findUnique({ where: { slug } });
    if (!tenant) {
      console.log(`• ${slug}: não encontrada`);
      continue;
    }
    const result = await prisma.$transaction((tx) => resetDemoData(tx, tenant.id), {
      timeout: 120_000,
    });
    console.log(
      `• ${tenant.name}: ${result.contacts} contatos, ${result.conversations} conversas, ` +
        `${result.messages} mensagens, ${result.appointments} agendamentos`,
    );
  }
} finally {
  await prisma.$disconnect();
}
