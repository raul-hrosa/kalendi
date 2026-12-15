import { Module } from '@nestjs/common';
import { GoogleModule } from '../google/google.module.js';
import { AppointmentsController } from './appointments/appointments.controller.js';
import { AppointmentsService } from './appointments/appointments.service.js';
import { AutomationController, AutomationService } from './automation/automation.controller.js';
import { ContactsController, ContactsService } from './contacts/contacts.controller.js';
import { ConversationsController } from './conversations/conversations.controller.js';
import { ConversationsService } from './conversations/conversations.service.js';
import { DashboardController, DashboardService } from './dashboard/dashboard.controller.js';
import { FaqController, FaqService } from './faq/faq.controller.js';
import { OverviewController } from './overview/overview.controller.js';
import { OverviewService } from './overview/overview.service.js';
import { SeriesController } from './series/series.controller.js';
import { SeriesService } from './series/series.service.js';
import { ServicesController, ServicesService } from './services/services.controller.js';
import { SettingsController, SettingsService } from './settings/settings.controller.js';

/**
 * API do painel da empresa (spec 7.3 a 7.8). Todas as rotas exigem token com empresa
 * ativa (guard global) e usam o client com escopo de tenant.
 */
@Module({
  imports: [GoogleModule],
  controllers: [
    ConversationsController,
    ContactsController,
    ServicesController,
    AppointmentsController,
    SeriesController,
    OverviewController,
    SettingsController,
    FaqController,
    AutomationController,
    DashboardController,
  ],
  providers: [
    ConversationsService,
    ContactsService,
    ServicesService,
    AppointmentsService,
    SeriesService,
    OverviewService,
    SettingsService,
    FaqService,
    AutomationService,
    DashboardService,
  ],
})
export class PanelModule {}
