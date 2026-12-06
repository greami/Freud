import { useCallback, useEffect, useState } from 'react';
import { api, setUnauthorizedHandler } from './api';
import Login from './pages/Login';
import Dashboard from './pages/Dashboard';
import Alerts from './pages/Alerts';
import AlertDetail from './pages/AlertDetail';
import Admin from './pages/Admin';

type User = { username: string; roles: string[] };
export type View = { page: 'dashboard' | 'alerts' | 'alert' | 'admin'; id?: number };

export default function App() {
  const [user, setUser] = useState<User | null>(null);
  const [checked, setChecked] = useState(false);
  const [view, setView] = useState<View>({ page: 'dashboard' });

  useEffect(() => {
    setUnauthorizedHandler(() => setUser(null));
    api<User>('/api/auth/me').then(setUser).catch(() => setUser(null)).finally(() => setChecked(true));
  }, []);

  const logout = useCallback(async () => {
    await api('/api/auth/logout', 'POST').catch(() => {});
    setUser(null);
  }, []);

  if (!checked) return null;
  if (!user) return <Login onLogin={setUser} />;

  const isAdmin = user.roles.includes('ADMIN');
  const nav = (page: View['page'], label: string) => (
    <button className={view.page === page || (page === 'alerts' && view.page === 'alert') ? 'active' : ''} onClick={() => setView({ page })}>
      {label}
    </button>
  );

  return (
    <>
      <header>
        <h1>Fraud Monitor</h1>
        <nav>
          {nav('dashboard', 'Dashboard')}
          {nav('alerts', 'Alert')}
          {nav('admin', 'Regole e liste')}
        </nav>
        <span className="spacer" />
        <span className="muted">{user.username} ({user.roles.join(', ')})</span>
        <button className="btn gray" onClick={logout}>Esci</button>
      </header>
      <main>
        {view.page === 'dashboard' && <Dashboard />}
        {view.page === 'alerts' && <Alerts open={(id) => setView({ page: 'alert', id })} />}
        {view.page === 'alert' && <AlertDetail id={view.id!} back={() => setView({ page: 'alerts' })} />}
        {view.page === 'admin' && <Admin isAdmin={isAdmin} />}
      </main>
    </>
  );
}
