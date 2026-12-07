import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api, fmtDate, fmtEur, setUnauthorizedHandler } from './api';

describe('api client', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    setUnauthorizedHandler(() => {});
  });

  it('sends cookies, CSRF header and JSON bodies', async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ ok: true }), { status: 200 }),
    );
    vi.stubGlobal('fetch', fetchMock);

    await expect(api('/api/example', 'POST', { value: 1 })).resolves.toEqual({ ok: true });

    expect(fetchMock).toHaveBeenCalledWith('/api/example', {
      method: 'POST',
      credentials: 'include',
      headers: {
        'X-Requested-With': 'fraud-ui',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ value: 1 }),
    });
  });

  it('returns undefined for an empty successful response', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 204 })));

    await expect(api('/api/logout', 'POST')).resolves.toBeUndefined();
  });

  it('invokes the unauthorized handler and parses JSON errors', async () => {
    const unauthorized = vi.fn();
    setUnauthorizedHandler(unauthorized);
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ message: 'Sessione scaduta' }), {
        status: 401,
        statusText: 'Unauthorized',
      }),
    ));

    await expect(api('/api/data')).rejects.toEqual(new ApiError(401, 'Sessione scaduta'));
    expect(unauthorized).toHaveBeenCalledOnce();
  });

  it('does not invoke the unauthorized handler for authentication failures', async () => {
    const unauthorized = vi.fn();
    setUnauthorizedHandler(unauthorized);
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ error: 'Credenziali non valide' }), { status: 401 }),
    ));

    await expect(api('/api/auth/login', 'POST', {})).rejects.toThrow('Credenziali non valide');
    expect(unauthorized).not.toHaveBeenCalled();
  });

  it('falls back to status text when an error body is not JSON', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(
      new Response('not json', { status: 500, statusText: 'Server Error' }),
    ));

    await expect(api('/api/data')).rejects.toEqual(new ApiError(500, 'Server Error'));
  });
});

describe('formatters', () => {
  it('formats euro values and nullish values', () => {
    expect(fmtEur(1234.5)).toContain('1234,50');
    expect(fmtEur(null)).toContain('0,00');
  });

  it('formats ISO dates for the Italian locale', () => {
    expect(fmtDate('2024-01-02T03:04:05.000Z')).toMatch(/2024/);
  });
});
