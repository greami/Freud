import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from './api';
import Admin from './pages/Admin';
import AlertDetail from './pages/AlertDetail';
import Alerts from './pages/Alerts';
import Dashboard from './pages/Dashboard';
import Login from './pages/Login';

vi.mock('./api', async () => {
  const actual = await vi.importActual<typeof import('./api')>('./api');
  return { ...actual, api: vi.fn() };
});

vi.mock('recharts', () => {
  const Chart = ({ children }: { children?: React.ReactNode }) => <div>{children}</div>;
  return {
    Bar: Chart,
    BarChart: Chart,
    CartesianGrid: Chart,
    Legend: Chart,
    Line: Chart,
    LineChart: Chart,
    ResponsiveContainer: Chart,
    Tooltip: Chart,
    XAxis: Chart,
    YAxis: Chart,
  };
});

const apiMock = vi.mocked(api);

beforeEach(() => {
  apiMock.mockReset();
});

afterEach(() => {
  cleanup();
});

describe('Login', () => {
  it('submits credentials and reports authentication errors', async () => {
    apiMock.mockRejectedValue(new Error('invalid'));
    render(<Login onLogin={vi.fn()} />);

    fireEvent.change(screen.getByPlaceholderText('Utente'), { target: { value: 'analyst' } });
    fireEvent.change(screen.getByPlaceholderText('Password'), { target: { value: 'wrong' } });
    fireEvent.submit(screen.getByRole('button', { name: 'Accedi' }));

    expect(await screen.findByText('Credenziali non valide')).toBeInTheDocument();
  });

  it('calls onLogin after a successful login', async () => {
    const onLogin = vi.fn();
    apiMock
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce({ username: 'admin', roles: ['ADMIN'] });
    render(<Login onLogin={onLogin} />);

    fireEvent.change(screen.getByPlaceholderText('Utente'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByPlaceholderText('Password'), { target: { value: 'secret' } });
    fireEvent.submit(screen.getByRole('button', { name: 'Accedi' }));

    await waitFor(() => expect(onLogin).toHaveBeenCalledWith({ username: 'admin', roles: ['ADMIN'] }));
  });
});

describe('Admin', () => {
  const rule = { code: 'R1', description: 'Test rule', enabled: true, weight: 1, threshold1: 2, threshold2: 3 };

  it('loads rules and allows an administrator to save and add a list entry', async () => {
    apiMock
      .mockResolvedValueOnce([rule])
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce([rule])
      .mockResolvedValueOnce([]);
    render(<Admin isAdmin />);

    expect(await screen.findByText('Test rule')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Salva' }));
    await waitFor(() => expect(apiMock).toHaveBeenCalledWith('/api/rules/R1', 'PUT', {
      enabled: true, weight: 1, threshold1: 2, threshold2: 3,
    }));

    fireEvent.change(screen.getByPlaceholderText('Valore'), { target: { value: 'abc' } });
    fireEvent.click(screen.getByRole('button', { name: 'Aggiungi' }));
    await waitFor(() => expect(apiMock).toHaveBeenCalledWith('/api/lists', 'POST', expect.objectContaining({ value: 'abc' })));
  });

  it('renders read-only mode and handles list loading failures', async () => {
    apiMock.mockResolvedValueOnce([rule]).mockRejectedValueOnce(new Error('offline'));
    render(<Admin isAdmin={false} />);

    expect(await screen.findByText(/Sola lettura/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Salva' })).not.toBeInTheDocument();
  });
});

describe('Alerts', () => {
  it('loads alerts, filters status and opens an alert', async () => {
    const open = vi.fn();
    apiMock.mockResolvedValue({
      content: [{
        alert: { id: 7, customerId: 'C1', status: 'NEW', decision: 'REVIEW', score: 80, amountEur: 10, createdAt: '2024-01-01' },
        transaction: { channel: 'CARD' },
      }],
      total: 1,
      page: 0,
      size: 20,
    });
    render(<Alerts open={open} />);

    expect(await screen.findByText('C1')).toBeInTheDocument();
    fireEvent.click(screen.getByText('C1'));
    expect(open).toHaveBeenCalledWith(7);
    fireEvent.change(screen.getByRole('combobox'), { target: { value: 'CONFIRMED_FRAUD' } });
    await waitFor(() => expect(apiMock).toHaveBeenLastCalledWith('/api/alerts?page=0&size=20&status=CONFIRMED_FRAUD'));
  });
});

describe('AlertDetail', () => {
  it('renders details and resolves a fraud alert', async () => {
    const back = vi.fn();
    apiMock
      .mockResolvedValueOnce({
        alert: { id: 7, customerId: 'C1', status: 'NEW', decision: 'REVIEW', score: 80, amountEur: 10, createdAt: '2024-01-01' },
        transaction: { id: 'tx-1', channel: 'CARD', sourceFormat: 'ISO8583', customerId: 'C1', amount: 10, amountEur: 10, currency: 'EUR', txTime: '2024-01-01', latencyMs: 5, score: 80, decision: 'REVIEW' },
        hits: [{ id: 1, rule: 'R1', severity: 3, weight: 1, contribution: 3, detail: 'test' }],
        customerHistory: [],
      })
      .mockResolvedValueOnce({
        alert: { id: 7, customerId: 'C1', status: 'NEW', decision: 'REVIEW', score: 80, amountEur: 10, createdAt: '2024-01-01' },
        transaction: { id: 'tx-1', channel: 'CARD', sourceFormat: 'ISO8583', customerId: 'C1', amount: 10, amountEur: 10, currency: 'EUR', txTime: '2024-01-01', latencyMs: 5, score: 80, decision: 'REVIEW' },
        hits: [{ id: 1, rule: 'R1', severity: 3, weight: 1, contribution: 3, detail: 'test' }],
        customerHistory: [],
      });
    render(<AlertDetail id={7} back={back} />);

    expect(await screen.findByText('Alert #7')).toBeInTheDocument();
    fireEvent.change(screen.getByPlaceholderText("Nota dell'analista"), { target: { value: 'reviewed' } });
    fireEvent.click(screen.getByRole('button', { name: 'Conferma frode' }));
    await waitFor(() => expect(apiMock).toHaveBeenCalledWith('/api/alerts/7/resolve', 'POST', {
      outcome: 'CONFIRMED_FRAUD', note: 'reviewed', addToBlacklist: false,
    }));
    fireEvent.click(screen.getByRole('button', { name: /Torna/ }));
    expect(back).toHaveBeenCalled();
  });

  it('shows an error when the detail cannot be loaded', async () => {
    apiMock.mockRejectedValue(new Error('missing'));
    render(<AlertDetail id={99} back={vi.fn()} />);
    expect(await screen.findByText('Alert non trovato')).toBeInTheDocument();
  });
});

describe('Dashboard', () => {
  it('renders KPI data and changes the selected range', async () => {
    apiMock.mockResolvedValueOnce({
      totals: { total: 10, total_amount: 100, approved: 5, review: 3, review_amount: 30, declined: 2, declined_amount: 20, avg_score: 40, latency_p50: 2, latency_p99: 8 },
      alertsByStatus: [],
      analystFeedback: { confirmed: 1, false_positive: 0, precision: 1, falsePositiveRatio: 0 },
      groundTruth: { tp: 1, fn: 0, fp: 0, tn: 9, precision: 1, recall: 1 },
    }).mockResolvedValueOnce([{ bucket: '2024-01-01T10:00:00Z', approve: 5, review: 3, decline: 2 }])
      .mockResolvedValueOnce([{ rule: 'R1', count: 2, avg_severity: 3 }])
      .mockResolvedValueOnce([{ scenario: 'FRAUD_CARD', total: 2, flagged: 2, declined: 1 }]);
    render(<Dashboard />);

    expect(await screen.findByText('Transazioni')).toBeInTheDocument();
    expect(screen.getByText('10')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '7 giorni' }));
    await waitFor(() => expect(apiMock).toHaveBeenCalledWith('/api/stats/summary?hours=168'));
  });

  it('shows a loading error', async () => {
    apiMock.mockRejectedValue(new Error('offline'));
    render(<Dashboard />);
    expect(await screen.findByText('Impossibile caricare i dati')).toBeInTheDocument();
  });
});
