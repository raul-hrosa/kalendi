import type { INestApplication } from '@nestjs/common';
import { DocumentBuilder, SwaggerModule } from '@nestjs/swagger';
import { SESSION_COOKIE } from '@rhrosa/contracts';
import { Logger } from 'nestjs-pino';
import { AllExceptionsFilter } from './common/errors/all-exceptions.filter.js';
import { originCheck } from './common/origin-check.js';
import { securityHeaders } from './common/security-headers.js';
import { docsEnabled, ENV, type Env } from './config/env.js';

export const API_PREFIX = 'api/v1';

/** Configuração comum à aplicação real e aos testes. */
export function configureApp(app: INestApplication) {
  const env = app.get<Env>(ENV);
  app.useLogger(app.get(Logger));
  app.setGlobalPrefix(API_PREFIX);
  app.useGlobalFilters(new AllExceptionsFilter());
  // Atrás de um proxy, `req.ip` precisa ser o do cliente; sem confiar em mais saltos do que existem.
  app.getHttpAdapter().getInstance().set('trust proxy', env.TRUST_PROXY_HOPS);
  app.use(securityHeaders(env));
  app.use(originCheck(env));
  app.enableCors({ origin: env.WEB_ORIGIN, credentials: true });
  app.enableShutdownHooks();

  if (!docsEnabled(env)) return env;

  const doc = new DocumentBuilder()
    .setTitle('RHROSA Automation API')
    .setVersion('0.1.0')
    .addBearerAuth()
    .addCookieAuth(SESSION_COOKIE)
    .build();
  SwaggerModule.setup('api/docs', app, () => SwaggerModule.createDocument(app, doc));
  return env;
}
