import { Module } from '@nestjs/common';
import { ENV, type Env } from '../config/env.js';
import { GOOGLE_CALENDAR, type GoogleCalendar } from './google-calendar.js';
import { GoogleConnectionService } from './google-connection.service.js';
import { GoogleHttpCalendar } from './google-http-calendar.js';
import { GoogleController } from './google.controller.js';
import { MeetService } from './meet.service.js';

/** Cliente HTTP quando as três variáveis existem; senão `null` e a função fica desligada. */
export function createGoogleCalendar(env: Env): GoogleCalendar | null {
  const { GOOGLE_CLIENT_ID: clientId, GOOGLE_CLIENT_SECRET: clientSecret, GOOGLE_REDIRECT_URI: redirectUri } = env;
  return clientId && clientSecret && redirectUri
    ? new GoogleHttpCalendar({ clientId, clientSecret, redirectUri })
    : null;
}

@Module({
  controllers: [GoogleController],
  providers: [
    { provide: GOOGLE_CALENDAR, inject: [ENV], useFactory: createGoogleCalendar },
    GoogleConnectionService,
    MeetService,
  ],
  exports: [GOOGLE_CALENDAR, GoogleConnectionService, MeetService],
})
export class GoogleModule {}
