import { Module } from '@nestjs/common';
import { ForgotRateLimiter } from './forgot-rate-limiter.js';
import { InvitesController } from './invites.controller.js';
import { InvitesService } from './invites.service.js';
import { PasswordResetController } from './password-reset.controller.js';
import { PasswordResetService } from './password-reset.service.js';

/** Convites e redefinição de senha (spec 3.3 e 7.1). O console gera; o aceite é público. */
@Module({
  controllers: [InvitesController, PasswordResetController],
  providers: [InvitesService, PasswordResetService, ForgotRateLimiter],
  exports: [InvitesService],
})
export class InvitesModule {}
