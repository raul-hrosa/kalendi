import { Global, Module } from '@nestjs/common';
import { APP_GUARD } from '@nestjs/core';
import { AuthController } from './auth.controller.js';
import { AuthGuard } from './auth.guard.js';
import { AuthService } from './auth.service.js';
import { LoginRateLimiter } from './login-rate-limiter.js';
import { SignupRateLimiter } from './signup-rate-limiter.js';
import { SignupService } from './signup.service.js';
import { TokenService } from './token.service.js';

/**
 * Autenticação do painel (spec 7.1). O AuthGuard é global: toda rota exige login,
 * salvo as marcadas com `@Public()` (veja auth.decorators.ts).
 */
@Global()
@Module({
  controllers: [AuthController],
  providers: [
    TokenService,
    AuthService,
    SignupService,
    SignupRateLimiter,
    LoginRateLimiter,
    { provide: APP_GUARD, useClass: AuthGuard },
  ],
  exports: [TokenService, AuthService],
})
export class AuthModule {}
