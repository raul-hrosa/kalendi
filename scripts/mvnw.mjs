// Roda o Maven Wrapper da API Java em qualquer sistema (cmd do Windows não entende "./mvnw").
// Uso: node scripts/mvnw.mjs spring-boot:run
import { spawn } from 'node:child_process';
import { resolve } from 'node:path';

const win = process.platform === 'win32';
const cwd = resolve(import.meta.dirname, '../apps/api-java');
const child = spawn(resolve(cwd, win ? 'mvnw.cmd' : 'mvnw'), process.argv.slice(2), { cwd, stdio: 'inherit', shell: win });
child.on('exit', (code) => process.exit(code ?? 1));
