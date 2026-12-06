/** Client API. La sessione e' nel cookie HttpOnly impostato dal backend: il JS non vede mai il token. */
export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

let onUnauthorized: () => void = () => {};
export const setUnauthorizedHandler = (fn: () => void) => (onUnauthorized = fn);

export async function api<T = unknown>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const res = await fetch(path, {
    method,
    credentials: 'include',
    headers: {
      'X-Requested-With': 'fraud-ui', // difesa CSRF richiesta dal backend per le richieste non-GET
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (res.status === 401 && !path.startsWith('/api/auth/')) {
    onUnauthorized();
  }
  if (!res.ok) {
    let msg = res.statusText;
    try {
      const j = await res.json();
      msg = j.message || j.error || msg;
    } catch {
      /* corpo non JSON */
    }
    throw new ApiError(res.status, msg);
  }
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export interface Tx {
  id: string; channel: string; sourceFormat: string; customerId: string; maskedPan?: string; amount: number; amountEur: number;
  currency: string; country?: string; merchantName?: string; mcc?: string; beneficiaryIban?: string; beneficiaryName?: string;
  deviceId?: string; ipAddress?: string; txTime: string; latencyMs: number; score: number; decision: string; testLabel?: string;
}
export interface Hit { id: number; rule: string; severity: number; weight: number; contribution: number; detail: string }
export interface Alert {
  id: number; transactionId: string; customerId: string; status: string; decision: string; score: number; amountEur: number;
  createdAt: string; assignedTo?: string; resolvedBy?: string; note?: string;
}
export interface RuleCfg { code: string; description: string; enabled: boolean; weight: number; threshold1: number; threshold2: number }
export interface ListEntry { id: number; listType: string; entryType: string; value: string; reason?: string; createdBy?: string; createdAt: string }

export const fmtEur = (n: number | null | undefined) =>
  new Intl.NumberFormat('it-IT', { style: 'currency', currency: 'EUR' }).format(Number(n ?? 0));
export const fmtDate = (s: string) => new Date(s).toLocaleString('it-IT');
