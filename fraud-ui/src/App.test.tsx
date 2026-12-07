import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App';
import { api, setUnauthorizedHandler } from './api';

vi.mock('./api', async () => {
  const actual = await vi.importActual<typeof import('./api')>('./api');
  return { ...actual, api: vi.fn(), setUnauthorizedHandler: vi.fn() };
});

vi.mock('./pages/Dashboard', () => ({ default: () => <div>Dashboard view</div> }));
vi.mock('./pages/Alerts', () => ({ default: ({ open }: { open: (id: number) => void }) => (
  <button onClick={() => open(4)}>Open alert</button>
) }));
vi.mock('./pages/AlertDetail', () => ({ default: ({ back }: { back: () => void }) => (
  <button onClick={back}>Back to alerts</button>
) }));
vi.mock('./pages/Admin', () => ({ default: ({ isAdmin }: { isAdmin: boolean }) => (
  <div>{isAdmin ? 'Admin view' : 'Read-only view'}</div>
) }));

const apiMock = vi.mocked(api);

beforeEach(() => {
  apiMock.mockReset();
  vi.mocked(setUnauthorizedHandler).mockReset();
});

describe('App', () => {
  it('shows the login form when the session is not authenticated', async () => {
    apiMock.mockRejectedValue(new Error('unauthenticated'));
    render(<App />);
    expect(await screen.findByText('Fraud Monitor - accesso')).toBeInTheDocument();
  });

  it('navigates between pages and logs out', async () => {
    apiMock.mockResolvedValue({ username: 'admin', roles: ['ADMIN'] });
    render(<App />);

    expect(await screen.findByText('Dashboard view')).toBeInTheDocument();
    expect(screen.getByText('admin (ADMIN)')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Alert' }));
    fireEvent.click(screen.getByRole('button', { name: 'Open alert' }));
    fireEvent.click(screen.getByRole('button', { name: 'Back to alerts' }));
    fireEvent.click(screen.getByRole('button', { name: 'Regole e liste' }));
    expect(screen.getByText('Admin view')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Esci' }));
    await waitFor(() => expect(screen.getByText('Fraud Monitor - accesso')).toBeInTheDocument());
  });
});
