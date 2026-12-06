import { useCallback, useEffect, useState } from 'react';
import { ListEntry, RuleCfg, api, fmtDate } from '../api';

export default function Admin({ isAdmin }: { isAdmin: boolean }) {
  const [rules, setRules] = useState<RuleCfg[]>([]);
  const [lists, setLists] = useState<ListEntry[]>([]);
  const [msg, setMsg] = useState('');
  const [form, setForm] = useState({ listType: 'BLACKLIST', entryType: 'IBAN', value: '', reason: '' });

  const load = useCallback(async () => {
    setRules(await api<RuleCfg[]>('/api/rules'));
    setLists(await api<ListEntry[]>('/api/lists').catch(() => []));
  }, []);
  useEffect(() => { load(); }, [load]);

  const edit = (code: string, patch: Partial<RuleCfg>) => setRules(rules.map((r) => (r.code === code ? { ...r, ...patch } : r)));

  async function saveRule(r: RuleCfg) {
    try {
      await api(`/api/rules/${r.code}`, 'PUT', { enabled: r.enabled, weight: r.weight, threshold1: r.threshold1, threshold2: r.threshold2 });
      setMsg(`Regola ${r.code} salvata (attiva entro pochi secondi)`);
    } catch (e) {
      setMsg('Errore: ' + (e as Error).message);
    }
  }

  async function addEntry() {
    try {
      await api('/api/lists', 'POST', form);
      setForm({ ...form, value: '', reason: '' });
      await load();
    } catch (e) {
      setMsg('Errore: ' + (e as Error).message);
    }
  }

  const num = (v: string) => (v === '' ? 0 : Number(v));
  return (
    <>
      {msg && <p className="muted">{msg}</p>}
      {!isAdmin && <p className="muted">Sola lettura: servono i privilegi ADMIN per modificare regole e liste.</p>}
      <div className="card">
        <h3>Regole e pesi</h3>
        <table>
          <thead><tr><th>Attiva</th><th>Regola</th><th>Descrizione</th><th>Peso</th><th>Soglia 1</th><th>Soglia 2</th><th></th></tr></thead>
          <tbody>
            {rules.map((r) => (
              <tr key={r.code}>
                <td><input type="checkbox" disabled={!isAdmin} checked={r.enabled} onChange={(e) => edit(r.code, { enabled: e.target.checked })} /></td>
                <td><b>{r.code}</b></td><td>{r.description}</td>
                <td><input type="number" step="0.1" min="0" max="5" style={{ width: 70 }} disabled={!isAdmin} value={r.weight} onChange={(e) => edit(r.code, { weight: num(e.target.value) })} /></td>
                <td><input type="number" style={{ width: 80 }} disabled={!isAdmin} value={r.threshold1} onChange={(e) => edit(r.code, { threshold1: num(e.target.value) })} /></td>
                <td><input type="number" style={{ width: 80 }} disabled={!isAdmin} value={r.threshold2} onChange={(e) => edit(r.code, { threshold2: num(e.target.value) })} /></td>
                <td>{isAdmin && <button className="btn" onClick={() => saveRule(r)}>Salva</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="card">
        <h3>Blacklist / Whitelist</h3>
        {isAdmin && (
          <div className="row" style={{ marginBottom: '.8rem' }}>
            <select value={form.listType} onChange={(e) => setForm({ ...form, listType: e.target.value })}><option>BLACKLIST</option><option>WHITELIST</option></select>
            <select value={form.entryType} onChange={(e) => setForm({ ...form, entryType: e.target.value })}>
              {['PAN', 'IBAN', 'IP', 'MERCHANT', 'DEVICE', 'CUSTOMER'].map((t) => <option key={t}>{t}</option>)}
            </select>
            <input placeholder="Valore" value={form.value} onChange={(e) => setForm({ ...form, value: e.target.value })} />
            <input placeholder="Motivo" value={form.reason} onChange={(e) => setForm({ ...form, reason: e.target.value })} />
            <button className="btn" disabled={!form.value} onClick={addEntry}>Aggiungi</button>
          </div>
        )}
        <table>
          <thead><tr><th>Lista</th><th>Tipo</th><th>Valore</th><th>Motivo</th><th>Creata da</th><th>Data</th><th></th></tr></thead>
          <tbody>
            {lists.map((l) => (
              <tr key={l.id}>
                <td><span className={'badge ' + l.listType}>{l.listType}</span></td><td>{l.entryType}</td><td>{l.value}</td>
                <td>{l.reason}</td><td>{l.createdBy}</td><td>{fmtDate(l.createdAt)}</td>
                <td>{isAdmin && <button className="btn red" onClick={async () => { await api(`/api/lists/${l.id}`, 'DELETE'); load(); }}>Rimuovi</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
