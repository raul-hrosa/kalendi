import { Module } from '@nestjs/common';
import { PublicBookingService } from './public-booking.service.js';
import { PublicRateLimiter } from './public-rate-limiter.js';
import { PublicController } from './public.controller.js';

/** Rotas públicas do psicólogo: link de agendamento e (Task 6) área do paciente. */
@Module({
  controllers: [PublicController],
  providers: [PublicBookingService, PublicRateLimiter],
  exports: [PublicBookingService, PublicRateLimiter],
})
export class PublicModule {}
