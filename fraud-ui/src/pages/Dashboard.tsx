import { useEffect, useState } from 'react';
import { Bar, BarChart, CartesianGrid, Legend, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { api, fmtEur } from '../api';

type Num = number | null | undefined;
interface Summary {
  totals: Record<string, number>;
  alertsByStatus: { status: string; count: number }[];
  analystFeedback: { confirmed: number; false_positive: number; precision: Num; falsePositiveRatio: Num };
  groundTruth: { tp: number; fn: number; fp: number; tn: number; precision: Num; recall: Num };
}
interface Point { bucket: string; approve: number; review: number; decline: number }
interface RuleStat { rule: string; count: number; avg_severity: number }
interface Scenario { scenario: string; total: number; flagged: number; declined: number }

const pct = (n: Num) => (n == null ? '-' : (n * 100).toFixed(1) + '%');
const RANGES = [{ h: 1, l: 'Ultima ora' }, { h: 6, l: '6 ore' }, { h: 24, l: '24 ore' }, { h: 168, l: '7 giorni' }];

export default function Dashboard() {
  const [hours, setHours] = useState(1);
  const [summary, setSummary] = useState<Summary | null>(null);
  const [series, setSeries] = useState<Point[]>([]);
  const [rules, setRules] = useState<RuleStat[]>([]);
  const [scenarios, setScenarios] = useState<Scenario[]>([]);
  const [error, setError] = useState('');

  useEffect(() => {
    let alive = true;
    const load = async () => {
      try {
        const [s, t, r, sc] = await Promise.all([
          api<Summary>(`/api/stats/summary?hours=${hours}`),
          api<Point[]>(`/api/stats/timeseries?hours=${hours}`),
          api<RuleStat[]>(`/api/stats/rules?hours=${hours}`),
          api<Scenario[]>(`/api/stats/scenarios?hours=${hours}`),
        ]);
        if (!alive) return;
        setSummary(s);
        setSeries(t.map((p) => ({ ...p, bucket: new Date(p.bucket).toLocaleTimeString('it-IT', { hour: '2-digit', minute: '2-digit' }) })));
        setRules(r);
        setScenarios(sc);
        setError('');
      } catch (e) {
        if (alive) setError('Impossibile caricare i dati');
      }
    };
    load();
    const t = setInterval(load, 5000);
    return () => {
      alive = false;
      clearInterval(t);
    };
  }, [hours]);

  if (!summary) return <p className="muted">{error || 'Caricamento...'}</p>;
  const t = summary.totals;
  const total = Number(t.total) || 0;
  const g = summary.groundTruth;
  const kpi = (l: string, v: string, sub?: string) => (
    <div className="card kpi"><div className="v">{v}</div><div className="l">{l}</div>{sub && <div className="muted">{sub}</div>}</div>
  );

  return (
    <>
      <div className="row" style={{ marginBottom: '1rem' }}>
        {RANGES.map((r) => (
          <button key={r.h} className={'btn ' + (hours === r.h ? '' : 'gray')} onClick={() => setHours(r.h)}>{r.l}</button>
        ))}
        {error && <span className="err">{error}</span>}
      </div>

      <div className="grid kpis">
        {kpi('Transazioni', total.toLocaleString('it-IT'), fmtEur(t.total_amount))}
        {kpi('Approvate', Number(t.approved).toLocaleString('it-IT'))}
        {kpi('In revisione', Number(t.review).toLocaleString('it-IT'), fmtEur(t.review_amount))}
        {kpi('Bloccate', Number(t.declined).toLocaleString('it-IT'), fmtEur(t.declined_amount) + ' evitati')}
        {kpi('Score medio', Number(t.avg_score).toFixed(1))}
        {kpi('Latenza p50 / p99', `${Number(t.latency_p50).toFixed(0)} / ${Number(t.latency_p99).toFixed(0)} ms`)}
      </div>

      <div className="card">
        <h3>Decisioni nel tempo</h3>
        <ResponsiveContainer width="100%" height={260}>
          <LineChart data={series}>
            <CartesianGrid strokeDasharray="3 3" /><XAxis dataKey="bucket" /><YAxis allowDecimals={false} /><Tooltip /><Legend />
            <Line type="monotone" dataKey="approve" name="Approvate" stroke="#10b981" dot={false} />
            <Line type="monotone" dataKey="review" name="Revisione" stroke="#f59e0b" dot={false} />
            <Line type="monotone" dataKey="decline" name="Bloccate" stroke="#ef4444" dot={false} />
          </LineChart>
        </ResponsiveContainer>
      </div>

      <div className="grid two">
        <div className="card">
          <h3>Regole piu' scattate</h3>
          <ResponsiveContainer width="100%" height={Math.max(180, rules.length * 28)}>
            <BarChart data={rules} layout="vertical" margin={{ left: 40 }}>
              <CartesianGrid strokeDasharray="3 3" /><XAxis type="number" allowDecimals={false} />
              <YAxis type="category" dataKey="rule" width={170} /><Tooltip />
              <Bar dataKey="count" name="Scatti" fill="#6366f1" />
            </BarChart>
          </ResponsiveContainer>
        </div>

        <div className="card">
          <h3>Valutazione del motore (contro le etichette del generatore)</h3>
          <table>
            <thead><tr><th></th><th>Segnalata (REVIEW/DECLINE)</th><th>Approvata</th></tr></thead>
            <tbody>
              <tr><th>Frode reale</th><td>{g.tp} (veri positivi)</td><td>{g.fn} (frodi mancate)</td></tr>
              <tr><th>Operazione lecita</th><td>{g.fp} (falsi positivi)</td><td>{g.tn} (veri negativi)</td></tr>
            </tbody>
          </table>
          <p>Precision <b>{pct(g.precision)}</b> &middot; Recall (detection rate) <b>{pct(g.recall)}</b></p>
          <p className="muted">
            Feedback analisti: {summary.analystFeedback.confirmed} frodi confermate, {summary.analystFeedback.false_positive} falsi positivi
            (precision {pct(summary.analystFeedback.precision)}).
          </p>
        </div>
      </div>

      <div className="card">
        <h3>Rilevamento per scenario</h3>
        <table>
          <thead><tr><th>Etichetta simulatore</th><th>Totale</th><th>Segnalate</th><th>Bloccate</th><th>Detection</th></tr></thead>
          <tbody>
            {scenarios.map((s) => {
              const rate = s.total ? s.flagged / s.total : 0;
              const fraud = s.scenario.startsWith('FRAUD');
              return (
                <tr key={s.scenario}>
                  <td>{s.scenario}</td><td>{s.total}</td><td>{s.flagged}</td><td>{s.declined}</td>
                  <td>
                    <div className="row"><div className="bar" style={{ width: 120 }}>
                      <div style={{ width: rate * 100 + '%', background: fraud ? '#10b981' : '#ef4444' }} />
                    </div>{pct(rate)} {fraud ? '' : '(falsi positivi)'}</div>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </>
  );
}
