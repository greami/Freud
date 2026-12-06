import { useCallback, useEffect, useState } from 'react';
import { Alert, Hit, Tx, api, fmtDate, fmtEur } from '../api';

interface Detail { alert: Alert; transaction: Tx; hits: Hit[]; customerHistory: Tx[] }

export default function AlertDetail({ id, back }: { id: number; back: () => void }) {
  const [d, setD] = useState<Detail | null>(null);
  const [note, setNote] = useState('');
  const [blacklist, setBlacklist] = useState(false);
  const [error, setError] = useState('');

  const load = useCallback(() => api<Detail>(`/api/alerts/${id}`).then(setD).catch(() => setError('Alert non trovato')), [id]);
  useEffect(() => { load(); }, [load]);

  if (!d) return <p className="err">{error || 'Caricamento...'}</p>;
  const { alert: a, transaction: t } = d;
  const open = a.status === 'NEW' || a.status === 'IN_REVIEW';

  async function act(path: string, body?: unknown) {
    setError('');
    try {
      await api(`/api/alerts/${id}/${path}`, 'POST', body ?? {});
      await load();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  const row = (l: string, v?: string | number | null) => v != null && v !== '' && <><dt>{l}</dt><dd>{v}</dd></>;

  return (
    <>
      <button className="btn gray" onClick={back}>&larr; Torna agli alert</button>
      <div className="grid two" style={{ marginTop: '1rem' }}>
        <div className="card">
          <h3>Alert #{a.id} <span className={'badge ' + a.status}>{a.status}</span> <span className={'badge ' + a.decision}>{a.decision}</span></h3>
          <dl>
            {row('Score', a.score)}
            {row('Assegnato a', a.assignedTo)}
            {row('Risolto da', a.resolvedBy)}
            {row('Nota', a.note)}
            {row('Creato', fmtDate(a.createdAt))}
          </dl>
          {open && (
            <div style={{ marginTop: '1rem' }}>
              <textarea rows={2} style={{ width: '100%' }} placeholder="Nota dell'analista" value={note} onChange={(e) => setNote(e.target.value)} />
              <label className="row muted"><input type="checkbox" checked={blacklist} onChange={(e) => setBlacklist(e.target.checked)} />
                Se frode, aggiungi beneficiario/PAN alla blacklist</label>
              <div className="row" style={{ marginTop: '.5rem' }}>
                {a.status === 'NEW' && <button className="btn gray" onClick={() => act('assign')}>Prendi in carico</button>}
                <button className="btn red" onClick={() => act('resolve', { outcome: 'CONFIRMED_FRAUD', note, addToBlacklist: blacklist })}>Conferma frode</button>
                <button className="btn green" onClick={() => act('resolve', { outcome: 'FALSE_POSITIVE', note, addToBlacklist: false })}>Falso positivo</button>
              </div>
            </div>
          )}
          {error && <p className="err">{error}</p>}
        </div>

        <div className="card">
          <h3>Transazione</h3>
          <dl>
            {row('ID', t.id)}{row('Canale', t.channel)}{row('Formato', t.sourceFormat)}{row('Cliente', t.customerId)}
            {row('Data evento', fmtDate(t.txTime))}{row('Importo', `${t.amount} ${t.currency} (${fmtEur(t.amountEur)})`)}
            {row('PAN', t.maskedPan)}{row('Paese', t.country)}{row('Esercente', t.merchantName)}{row('MCC', t.mcc)}
            {row('Beneficiario', t.beneficiaryName)}{row('IBAN beneficiario', t.beneficiaryIban)}
            {row('Device', t.deviceId)}{row('IP', t.ipAddress)}{row('Latenza', t.latencyMs + ' ms')}
            {row('Etichetta simulatore', t.testLabel)}
          </dl>
        </div>
      </div>

      <div className="card">
        <h3>Perche' e' stata segnalata (regole scattate)</h3>
        <table>
          <thead><tr><th>Regola</th><th>Gravita'</th><th>Peso</th><th>Contributo</th><th>Dettaglio</th></tr></thead>
          <tbody>
            {d.hits.map((h) => (
              <tr key={h.id}><td>{h.rule}</td><td>{h.severity}</td><td>{h.weight}</td><td>{h.contribution.toFixed(1)}</td><td>{h.detail}</td></tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="card">
        <h3>Ultime operazioni del cliente</h3>
        <table>
          <thead><tr><th>Data</th><th>Canale</th><th>Importo</th><th>Paese</th><th>Dettaglio</th><th>Score</th><th>Decisione</th></tr></thead>
          <tbody>
            {d.customerHistory.map((h) => (
              <tr key={h.id}>
                <td>{fmtDate(h.txTime)}</td><td>{h.channel}</td><td>{fmtEur(h.amountEur)}</td><td>{h.country}</td>
                <td>{h.merchantName || h.beneficiaryName}</td><td>{h.score}</td>
                <td><span className={'badge ' + h.decision}>{h.decision}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
