import { afterEach, describe, expect, it, vi } from 'vitest';
import { AsaasGateway } from '../src/billing/asaas-gateway.js';

const ok = (body: object) => new Response(JSON.stringify(body), { status: 200 });

afterEach(() => vi.unstubAllGlobals());

describe('AsaasGateway', () => {
  it('cria cliente e assinatura mensal com o valor do plano e devolve a página de pagamento', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(ok({ id: 'cus_1' }))
      .mockResolvedValueOnce(ok({ id: 'sub_1' }))
      .mockResolvedValueOnce(ok({ data: [{ invoiceUrl: 'https://asaas.test/i/1' }] }));
    vi.stubGlobal('fetch', fetchMock);

    const result = await new AsaasGateway('chave-secreta', 'https://asaas.test/v3').createSubscription({
      name: 'Helena',
      email: 'h@exemplo.com',
      planKey: 'COMPLETE',
      tenantId: 'tenant-1',
    });

    expect(result).toEqual({ customerId: 'cus_1', subscriptionId: 'sub_1', checkoutUrl: 'https://asaas.test/i/1' });
    const [customerUrl, customerInit] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(customerUrl).toBe('https://asaas.test/v3/customers');
    expect((customerInit.headers as Record<string, string>)['access_token']).toBe('chave-secreta');
    const subscription = JSON.parse((fetchMock.mock.calls[1] as [string, RequestInit])[1].body as string);
    expect(subscription).toMatchObject({ customer: 'cus_1', cycle: 'MONTHLY', value: 49.9, externalReference: 'tenant-1' });
  });

  it('erro do provedor vira 503 sem vazar a chave', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{"errors":[]}', { status: 400 })));
    const error = await new AsaasGateway('chave-secreta', 'https://asaas.test/v3')
      .createSubscription({ name: 'H', email: 'h@exemplo.com', planKey: 'BASIC', tenantId: 't' })
      .catch((e: Error) => e);
    expect((error as unknown as { status: number }).status).toBe(503);
    expect((error as Error).message).not.toContain('chave-secreta');
  });
});
