'use client';

import { ContactsView } from '@/components/contacts/contacts-view';
import { usePanel } from '@/components/panel/panel-context';
import { PatientsTable } from '@/components/psy/patients-table';

export default function ContactsPage() {
  const { tenant } = usePanel();
  return tenant.businessType === 'PSYCHOLOGIST' ? <PatientsTable /> : <ContactsView />;
}
