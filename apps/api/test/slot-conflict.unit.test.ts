import { describe, expect, it } from 'vitest';
import { EXCLUSION_VIOLATION } from '../src/common/slot-conflict.js';

describe('EXCLUSION_VIOLATION', () => {
  it.each([
    'conflicting key value violates exclusion constraint "appointments_no_overlap"',
    'ERROR: 23P01',
    'Transaction failed due to a write conflict or a deadlock. Please retry your transaction',
    'deadlock detected',
  ])('reconhece: %s', (message) => {
    expect(EXCLUSION_VIOLATION.test(message)).toBe(true);
  });

  it('não reconhece erros comuns', () => {
    expect(EXCLUSION_VIOLATION.test('connection refused')).toBe(false);
  });
});
