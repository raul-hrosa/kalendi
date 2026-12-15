import { Module } from '@nestjs/common';
import { PatientAccessService } from './patient-access.service.js';
import { PatientController } from './patient.controller.js';
import { PatientSessionGuard, PatientSessionService } from './patient-session.service.js';
import { PublicBookingService } from './public-booking.service.js';
import { PublicRateLimiter } from './public-rate-limiter.js';
import { PublicController } from './public.controller.js';

/** Rotas públicas do psicólogo: link de agendamento e (Task 6) área do paciente. */
@Module({
  controllers: [PublicController, PatientController],
  providers: [
    PublicBookingService,
    PublicRateLimiter,
    PatientAccessService,
    PatientSessionService,
    PatientSessionGuard,
  ],
  exports: [PublicBookingService, PublicRateLimiter],
})
export class PublicModule {}
