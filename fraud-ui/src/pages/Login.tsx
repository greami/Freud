import { FormEvent, useState } from 'react';
import { api } from '../api';

export default function Login({ onLogin }: { onLogin: (u: { username: string; roles: string[] }) => void }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    try {
      await api('/api/auth/login', 'POST', { username, password });
      onLogin(await api('/api/auth/me'));
    } catch {
      setError('Credenziali non valide');
    }
  }

  return (
    <form className="card login" onSubmit={submit}>
      <h3>Fraud Monitor - accesso</h3>
      <input placeholder="Utente" autoFocus value={username} onChange={(e) => setUsername(e.target.value)} />
      <input placeholder="Password" type="password" value={password} onChange={(e) => setPassword(e.target.value)} />
      {error && <p className="err">{error}</p>}
      <button className="btn" type="submit">Accedi</button>
    </form>
  );
}
