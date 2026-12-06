import { useEffect, useState } from 'react';
import { Alert, Tx, api, fmtDate, fmtEur } from '../api';

interface Page { content: { alert: Alert; transaction: Tx }[]; total: number; page: number; size: number }
const STATUSES = ['', 'NEW', 'IN_REVIEW', 'CONFIRMED_FRAUD', 'FALSE_POSITIVE'];

export default function Alerts({ open }: { open: (id: number) => void }) {
  const [status, setStatus] = useState('NEW');
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page | null>(null);

  useEffect(() => {
    let alive = true;
    const load = () =>
      api<Page>(`/api/alerts?page=${page}&size=20${status ? `&status=${status}` : ''}`).then((d) => alive && setData(d)).catch(() => {});
    load();
    const t = setInterval(load, 5000);
    return () => {
      alive = false;
      clearInterval(t);
    };
  }, [status, page]);

  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;
  return (
    <div className="card">
      <div className="row" style={{ marginBottom: '.8rem' }}>
        <h3 style={{ margin: 0 }}>Alert</h3>
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
          {STATUSES.map((s) => <option key={s} value={s}>{s || 'Tutti'}</option>)}
        </select>
        <span className="muted">{data?.total ?? 0} risultati</span>
      </div>
      <table>
        <thead><tr><th>#</th><th>Data</th><th>Cliente</th><th>Canale</th><th>Importo</th><th>Score</th><th>Decisione</th><th>Stato</th></tr></thead>
        <tbody>
          {data?.content.map(({ alert: a, transaction: t }) => (
            <tr key={a.id} className="click" onClick={() => open(a.id)}>
              <td>{a.id}</td><td>{fmtDate(a.createdAt)}</td><td>{a.customerId}</td><td>{t?.channel}</td>
              <td>{fmtEur(a.amountEur)}</td>
              <td><div className="row"><div className="bar"><div style={{ width: a.score + '%' }} /></div>{a.score}</div></td>
              <td><span className={'badge ' + a.decision}>{a.decision}</span></td>
              <td><span className={'badge ' + a.status}>{a.status}</span></td>
            </tr>
          ))}
        </tbody>
      </table>
      <div className="pager">
        <button className="btn gray" disabled={page === 0} onClick={() => setPage(page - 1)}>Precedente</button>
        <span>Pagina {page + 1} / {pages}</span>
        <button className="btn gray" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Successiva</button>
      </div>
    </div>
  );
}
