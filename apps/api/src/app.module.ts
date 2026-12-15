import { Module } from '@nestjs/common';
import { ClsModule } from 'nestjs-cls';
import { LoggerModule } from 'nestjs-pino';
import { AuditModule } from './audit/audit.service.js';
import { AuthModule } from './auth/auth.module.js';
import { resolveRequestId } from './common/context/request-context.js';
import { requestSerializer } from './common/log-serializers.js';
import { ConfigModule } from './config/config.module.js';
import { ENV, type Env } from './config/env.js';
import { DatabaseModule } from './database/database.module.js';
import { BillingModule } from './billing/billing.module.js';
import { MailModule } from './mail/mail.module.js';
import { MessagingModule } from './messaging/messaging.module.js';
import { WhatsAppModule } from './channels/whatsapp/whatsapp.module.js';
import { HealthController } from './health/health.controller.js';
import { DemoModule } from './demo/demo.controller.js';
import { InvitesModule } from './invites/invites.module.js';
import { GoogleModule } from './google/google.module.js';
import { PanelModule } from './panel/panel.module.js';
import { PlatformModule } from './platform/platform.module.js';
import { PublicModule } from './public/public.module.js';
import { SimulatorModule } from './simulator/simulator.module.js';

@Module({
  imports: [
    ConfigModule,
    ClsModule.forRoot({
      global: true,
      middleware: { mount: true, generateId: true, idGenerator: (req) => resolveRequestId(req) },
    }),
    LoggerModule.forRootAsync({
      inject: [ENV],
      useFactory: (env: Env) => ({
        pinoHttp: {
          level: env.LOG_LEVEL,
          genReqId: (req, res) => resolveRequestId(req, res),
          customAttributeKeys: { reqId: 'request_id' },
          // Sem cabeçalhos nem corpo, e com o token dos convites mascarado na URL.
          serializers: { req: requestSerializer },
          redact: ['req.headers.authorization', 'req.headers.cookie', 'res.headers["set-cookie"]'],
          autoLogging: { ignore: (req) => req.url?.endsWith('/health') ?? false },
          transport:
            env.NODE_ENV === 'development'
              ? { target: 'pino-pretty', options: { singleLine: true } }
              : undefined,
        },
        // tenant_id e user_id (PinoLogger.assign no AuthGuard) também na linha "request completed".
        assignResponse: true,
      }),
    }),
    DatabaseModule,
    AuditModule,
    MailModule,
    AuthModule,
    BillingModule,
    MessagingModule,
    WhatsAppModule,
    SimulatorModule,
    PublicModule,
    GoogleModule,
    PanelModule,
    DemoModule,
    InvitesModule,
    PlatformModule,
  ],
  controllers: [HealthController],
})
export class AppModule {}
