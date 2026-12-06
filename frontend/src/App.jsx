import { useCallback, useEffect, useState } from 'react';

const STATUS_BADGE = {
  'LEAK ALERT': 'bg-red-100 text-red-700 border-red-200',
  'OVER QUOTA': 'bg-amber-100 text-amber-800 border-amber-200',
  OK: 'bg-emerald-100 text-emerald-700 border-emerald-200',
  'No data': 'bg-slate-100 text-slate-600 border-slate-200',
};

const TABS = [
  { id: 'dashboard', label: 'Dashboard' },
  { id: 'units', label: 'Units' },
  { id: 'log', label: 'Log Usage' },
  { id: 'reports', label: 'Alerts & Report' },
];

function todayIso() {
  return new Date().toISOString().slice(0, 10);
}

export default function App() {
  const [activeTab, setActiveTab] = useState('dashboard');
  const [selectedMonth, setSelectedMonth] = useState('');
  const [data, setData] = useState(null);
  const [notice, setNotice] = useState(null); // { type: 'ok' | 'err', text: string }

  // Add Unit form
  const [unitForm, setUnitForm] = useState({
    id: '',
    type: 'Flat',
    ownerName: '',
    occupants: '3',
    quota: '50000',
  });

  // Log Usage form + history
  const [logForm, setLogForm] = useState({
    unitId: '',
    date: todayIso(),
    litres: '',
    nightLitres: '0',
  });
  const [history, setHistory] = useState([]);

  // Report text
  const [reportText, setReportText] = useState('');

  const showOk = (text) => setNotice({ type: 'ok', text });
  const showErr = (text) => setNotice({ type: 'err', text });

  const fetchDashboard = useCallback(async (monthOverride) => {
    const m = monthOverride ?? selectedMonth;
    const query = m ? `?month=${encodeURIComponent(m)}` : '';
    const res = await fetch(`/api/dashboard${query}`);
    const json = await res.json();
    if (!res.ok) throw new Error(json.error || 'Failed to load dashboard.');
    setData(json);
    if (!selectedMonth && json.month) {
      setSelectedMonth(json.month);
    }
    return json;
  }, [selectedMonth]);

  const fetchHistory = useCallback(async (unitId) => {
    if (!unitId) {
      setHistory([]);
      return;
    }
    const res = await fetch(`/api/units/${encodeURIComponent(unitId)}/records`);
    if (!res.ok) {
      setHistory([]);
      return;
    }
    setHistory(await res.json());
  }, []);

  // Initial load + 5-second background refresh to mirror LeakMonitor daemon scans
  useEffect(() => {
    fetchDashboard().catch((err) => showErr(err.message));
    const timer = setInterval(() => {
      fetchDashboard().catch(() => {});
    }, 5000);
    return () => clearInterval(timer);
  }, [fetchDashboard]);

  // Keep selected unit in Log Usage synced with available units
  useEffect(() => {
    const units = data?.units || [];
    if (units.length === 0) {
      if (logForm.unitId) {
        setLogForm((f) => ({ ...f, unitId: '' }));
      }
      setHistory([]);
      return;
    }
    const exists = units.some((u) => u.id === logForm.unitId);
    const activeId = exists ? logForm.unitId : units[0].id;
    if (activeId !== logForm.unitId) {
      setLogForm((f) => ({ ...f, unitId: activeId }));
    }
    fetchHistory(activeId);
  }, [data, logForm.unitId, fetchHistory]);

  async function handleLoadDemo() {
    if (data?.units?.length > 0) {
      const confirmed = window.confirm('Replace existing units and readings with demo data?');
      if (!confirmed) return;
    }
    try {
      const res = await fetch('/api/demo', { method: 'POST' });
      const json = await res.json();
      if (!res.ok) throw new Error(json.error || 'Failed to load demo data.');
      await fetchDashboard();
      await handleGenerateReport();
      showOk(json.message);
    } catch (err) {
      showErr(err.message);
    }
  }

  async function handleAddUnit(e) {
    e.preventDefault();
    try {
      const res = await fetch('/api/units', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(unitForm),
      });
      const json = await res.json();
      if (!res.ok) throw new Error(json.error || 'Could not add unit.');
      setUnitForm((f) => ({ ...f, id: '', ownerName: '' }));
      await fetchDashboard();
      showOk(json.message);
    } catch (err) {
      showErr(err.message);
    }
  }

  async function handleRemoveUnit(id) {
    if (!window.confirm(`Remove unit ${id} and all its readings?`)) return;
    try {
      const res = await fetch(`/api/units/${encodeURIComponent(id)}`, { method: 'DELETE' });
      const json = await res.json();
      if (!res.ok) throw new Error(json.error || 'Could not remove unit.');
      await fetchDashboard();
      showOk(json.message);
    } catch (err) {
      showErr(err.message);
    }
  }

  async function handleSaveReading(e) {
    e.preventDefault();
    try {
      const res = await fetch('/api/readings', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(logForm),
      });
      const json = await res.json();
      if (!res.ok) throw new Error(json.error || 'Invalid reading.');
      setLogForm((f) => ({ ...f, litres: '', nightLitres: '0' }));
      await fetchDashboard();
      await fetchHistory(logForm.unitId);
      showOk(json.message);
    } catch (err) {
      showErr(err.message);
    }
  }

  async function handleGenerateReport() {
    const m = selectedMonth || data?.month || '';
    const res = await fetch(`/api/report?month=${encodeURIComponent(m)}`);
    const json = await res.json();
    if (!res.ok) throw new Error(json.error || 'Failed to generate report.');
    setReportText(json.reportText);
    showOk(`Generated monthly report for ${m}.`);
  }

  function handleDownloadReport() {
    if (!reportText) return;
    const blob = new Blob([reportText], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `water-audit-${selectedMonth || 'report'}.txt`;
    a.click();
    URL.revokeObjectURL(url);
  }

  async function handleUploadCsv(e) {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    try {
      const text = await file.text();
      const res = await fetch('/api/csv', {
        method: 'POST',
        headers: { 'Content-Type': 'text/csv' },
        body: text,
      });
      const json = await res.json();
      if (!res.ok) throw new Error(json.error || 'Invalid CSV file.');
      await fetchDashboard();
      await handleGenerateReport();
      showOk(json.message);
    } catch (err) {
      showErr(err.message);
    }
  }

  const units = data?.units || [];
  const alerts = data?.alerts || [];
  const summary = data?.summary || {
    unitsCount: 0,
    totalUsage: 0,
    totalBill: 0,
    savedLitres: 0,
    alertCount: 0,
  };
  const maxChartValue = Math.max(
    1,
    ...units.map((u) => Math.max(u.usage, u.quota))
  );

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      {/* Header */}
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-4 py-4">
          <div>
            <p className="text-xs font-semibold tracking-wider text-blue-600 uppercase">
              UN SDG 6 &amp; SDG 11 &bull; Java OOP Project
            </p>
            <h1 className="text-xl font-bold text-slate-900">
              Apartment Water Audit System
            </h1>
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <label className="flex items-center gap-2 text-sm text-slate-600">
              <span>Billing Month:</span>
              <select
                value={selectedMonth}
                onChange={(e) => {
                  const next = e.target.value;
                  setSelectedMonth(next);
                  fetchDashboard(next).catch((err) => showErr(err.message));
                }}
                className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-800 focus:border-blue-500 focus:outline-none"
              >
                {(data?.availableMonths || []).map((m) => (
                  <option key={m.value} value={m.value}>
                    {m.label}
                  </option>
                ))}
              </select>
            </label>

            <button
              onClick={handleLoadDemo}
              className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-blue-700 cursor-pointer"
            >
              Load Demo Data
            </button>
          </div>
        </div>

        {/* Navigation Tabs */}
        <div className="mx-auto flex max-w-6xl gap-1 px-4">
          {TABS.map((tab) => {
            const isActive = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                onClick={() => setActiveTab(tab.id)}
                className={`border-b-2 px-4 py-2.5 text-sm font-medium transition cursor-pointer ${
                  isActive
                    ? 'border-blue-600 text-blue-600'
                    : 'border-transparent text-slate-600 hover:text-slate-900'
                }`}
              >
                {tab.label}
                {tab.id === 'reports' && alerts.length > 0 && (
                  <span className="ml-2 rounded-full bg-red-100 px-2 py-0.5 text-xs font-semibold text-red-700">
                    {alerts.length}
                  </span>
                )}
              </button>
            );
          })}
        </div>
      </header>

      <main className="mx-auto max-w-6xl space-y-6 px-4 py-6">
        {/* Status / Exception Banner */}
        {notice && (
          <div
            className={`flex items-center justify-between rounded-lg border px-4 py-2.5 text-sm ${
              notice.type === 'err'
                ? 'border-red-200 bg-red-50 text-red-800'
                : 'border-emerald-200 bg-emerald-50 text-emerald-800'
            }`}
          >
            <span>{notice.text}</span>
            <button
              onClick={() => setNotice(null)}
              className="ml-4 font-semibold opacity-70 hover:opacity-100 cursor-pointer"
            >
              Dismiss
            </button>
          </div>
        )}

        {/* 4 Summary Cards */}
        <section className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <StatCard
            label="Units Monitored"
            value={summary.unitsCount}
            accent="border-t-blue-600"
          />
          <StatCard
            label="Monthly Usage"
            value={`${Math.round(summary.totalUsage).toLocaleString()} L`}
            accent="border-t-teal-600"
          />
          <StatCard
            label="Est. Saved vs Last Month"
            value={`${Math.round(summary.savedLitres).toLocaleString()} L`}
            accent="border-t-emerald-600"
          />
          <StatCard
            label="Active Leak Alerts"
            value={summary.alertCount}
            accent="border-t-red-600"
          />
        </section>

        {/* TAB 1: DASHBOARD */}
        {activeTab === 'dashboard' && (
          <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs">
            <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-base font-semibold text-slate-800">
                Usage vs Monthly Quota &mdash; {data?.monthLabel || ''}
              </h2>
              <div className="flex items-center gap-4 text-xs text-slate-600">
                <span className="flex items-center gap-1.5">
                  <span className="inline-block h-3 w-3 rounded-xs bg-emerald-500" />
                  Within Quota
                </span>
                <span className="flex items-center gap-1.5">
                  <span className="inline-block h-3 w-3 rounded-xs bg-red-500" />
                  Over Quota
                </span>
                <span className="flex items-center gap-1.5">
                  <span className="inline-block h-3 w-0.5 bg-slate-800" />
                  Quota Marker
                </span>
              </div>
            </div>

            {units.length === 0 ? (
              <div className="rounded-lg border border-dashed border-slate-300 py-14 text-center text-sm text-slate-500">
                No units yet. Click <strong>Load Demo Data</strong> above or add units in the{' '}
                <strong>Units</strong> tab.
              </div>
            ) : (
              <div className="space-y-3">
                {units.map((u) => {
                  const usagePct = Math.min(100, (u.usage / maxChartValue) * 100);
                  const quotaPct = Math.min(100, (u.quota / maxChartValue) * 100);
                  const isOver = u.quota > 0 && u.usage > u.quota;
                  return (
                    <div key={u.id} className="grid grid-cols-12 items-center gap-3 text-sm">
                      <div className="col-span-3 truncate font-medium text-slate-700 sm:col-span-2">
                        {u.id}{' '}
                        <span className="text-xs font-normal text-slate-400">({u.type})</span>
                      </div>
                      <div className="relative col-span-6 h-6 rounded bg-slate-100 sm:col-span-7">
                        <div
                          className={`h-full rounded transition-all ${
                            isOver ? 'bg-red-500' : 'bg-emerald-500'
                          }`}
                          style={{ width: `${usagePct}%` }}
                        />
                        <div
                          title={`Quota: ${Math.round(u.quota).toLocaleString()} L`}
                          className="absolute top-0 bottom-0 w-0.5 bg-slate-900"
                          style={{ left: `${quotaPct}%` }}
                        />
                      </div>
                      <div className="col-span-3 text-right text-xs text-slate-600">
                        <span className="font-semibold text-slate-800">
                          {Math.round(u.usage).toLocaleString()}
                        </span>{' '}
                        / {Math.round(u.quota).toLocaleString()} L
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </section>
        )}

        {/* TAB 2: UNITS */}
        {activeTab === 'units' && (
          <div className="space-y-6">
            {/* Add Unit Form */}
            <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs">
              <h2 className="mb-3 text-base font-semibold text-slate-800">Add a Unit</h2>
              <form onSubmit={handleAddUnit} className="grid grid-cols-1 gap-3 sm:grid-cols-6">
                <input
                  type="text"
                  placeholder="Unit ID (e.g. C-101)"
                  value={unitForm.id}
                  onChange={(e) => setUnitForm({ ...unitForm, id: e.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
                <select
                  value={unitForm.type}
                  onChange={(e) => setUnitForm({ ...unitForm, type: e.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value="Flat">Flat</option>
                  <option value="Villa">Villa</option>
                  <option value="Common Area">Common Area</option>
                </select>
                <input
                  type="text"
                  placeholder="Owner / Area Name"
                  value={unitForm.ownerName}
                  onChange={(e) => setUnitForm({ ...unitForm, ownerName: e.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm sm:col-span-2"
                />
                {unitForm.type === 'Common Area' ? (
                  <input
                    type="number"
                    placeholder="Quota (L/month)"
                    value={unitForm.quota}
                    onChange={(e) => setUnitForm({ ...unitForm, quota: e.target.value })}
                    className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                ) : (
                  <input
                    type="number"
                    placeholder="Occupants"
                    value={unitForm.occupants}
                    onChange={(e) => setUnitForm({ ...unitForm, occupants: e.target.value })}
                    className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                )}
                <button
                  type="submit"
                  className="rounded-lg bg-slate-900 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-800 cursor-pointer"
                >
                  Add Unit
                </button>
              </form>
            </section>

            {/* Units Table */}
            <section className="overflow-x-auto rounded-xl border border-slate-200 bg-white shadow-xs">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-slate-200 bg-slate-50 text-xs font-semibold text-slate-600 uppercase">
                  <tr>
                    <th className="px-4 py-3">ID</th>
                    <th className="px-4 py-3">Type</th>
                    <th className="px-4 py-3">Owner / Area</th>
                    <th className="px-4 py-3 text-right">Quota (L)</th>
                    <th className="px-4 py-3 text-right">Used (L)</th>
                    <th className="px-4 py-3 text-right">Bill (Rs.)</th>
                    <th className="px-4 py-3">Score</th>
                    <th className="px-4 py-3">Status</th>
                    <th className="px-4 py-3 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {units.length === 0 ? (
                    <tr>
                      <td colSpan={9} className="px-4 py-8 text-center text-slate-500">
                        No units registered yet.
                      </td>
                    </tr>
                  ) : (
                    units.map((u) => (
                      <tr key={u.id} className="hover:bg-slate-50">
                        <td className="px-4 py-2.5 font-semibold">{u.id}</td>
                        <td className="px-4 py-2.5 text-slate-600">{u.type}</td>
                        <td className="px-4 py-2.5">{u.ownerName}</td>
                        <td className="px-4 py-2.5 text-right">{Math.round(u.quota).toLocaleString()}</td>
                        <td className="px-4 py-2.5 text-right">{Math.round(u.usage).toLocaleString()}</td>
                        <td className="px-4 py-2.5 text-right font-medium">
                          Rs. {u.bill.toFixed(2)}
                        </td>
                        <td className="px-4 py-2.5 text-slate-700">
                          {u.hasData ? `${u.score} (${u.scoreLabel})` : '-'}
                        </td>
                        <td className="px-4 py-2.5">
                          <span
                            className={`inline-block rounded-full border px-2.5 py-0.5 text-xs font-semibold ${
                              STATUS_BADGE[u.status] || STATUS_BADGE['No data']
                            }`}
                          >
                            {u.status}
                          </span>
                        </td>
                        <td className="px-4 py-2.5 text-right">
                          <button
                            onClick={() => handleRemoveUnit(u.id)}
                            className="text-xs font-semibold text-red-600 hover:underline cursor-pointer"
                          >
                            Remove
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </section>
          </div>
        )}

        {/* TAB 3: LOG USAGE */}
        {activeTab === 'log' && (
          <div className="space-y-6">
            <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs">
              <h2 className="mb-3 text-base font-semibold text-slate-800">Log Daily Meter Reading</h2>
              <form onSubmit={handleSaveReading} className="grid grid-cols-1 gap-3 sm:grid-cols-5">
                <select
                  value={logForm.unitId}
                  onChange={(e) => {
                    const nextId = e.target.value;
                    setLogForm({ ...logForm, unitId: nextId });
                    fetchHistory(nextId);
                  }}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                >
                  {units.length === 0 && <option value="">No units</option>}
                  {units.map((u) => (
                    <option key={u.id} value={u.id}>
                      {u.id} ({u.type})
                    </option>
                  ))}
                </select>
                <input
                  type="date"
                  value={logForm.date}
                  onChange={(e) => setLogForm({ ...logForm, date: e.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
                <input
                  type="number"
                  step="any"
                  placeholder="Total Litres"
                  value={logForm.litres}
                  onChange={(e) => setLogForm({ ...logForm, litres: e.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
                <input
                  type="number"
                  step="any"
                  placeholder="Night 1-5 AM (L)"
                  value={logForm.nightLitres}
                  onChange={(e) => setLogForm({ ...logForm, nightLitres: e.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
                <button
                  type="submit"
                  className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-700 cursor-pointer"
                >
                  Save Reading
                </button>
              </form>
            </section>

            <section className="overflow-x-auto rounded-xl border border-slate-200 bg-white shadow-xs">
              <div className="border-b border-slate-200 px-4 py-3 text-sm font-semibold text-slate-700">
                Reading History {logForm.unitId ? `for ${logForm.unitId}` : ''} (Latest First)
              </div>
              <table className="w-full text-left text-sm">
                <thead className="border-b border-slate-200 bg-slate-50 text-xs font-semibold text-slate-600 uppercase">
                  <tr>
                    <th className="px-4 py-2.5">Date</th>
                    <th className="px-4 py-2.5 text-right">Total (L)</th>
                    <th className="px-4 py-2.5 text-right">Night 1-5 AM (L)</th>
                    <th className="px-4 py-2.5 text-right">Night Share</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {history.length === 0 ? (
                    <tr>
                      <td colSpan={4} className="px-4 py-8 text-center text-slate-500">
                        No readings recorded yet for this unit.
                      </td>
                    </tr>
                  ) : (
                    history.map((r) => {
                      const share = r.litres > 0 ? ((r.nightLitres / r.litres) * 100).toFixed(1) : '0.0';
                      return (
                        <tr key={r.date}>
                          <td className="px-4 py-2 font-medium">{r.date}</td>
                          <td className="px-4 py-2 text-right">{r.litres.toFixed(1)}</td>
                          <td className="px-4 py-2 text-right">{r.nightLitres.toFixed(1)}</td>
                          <td className="px-4 py-2 text-right text-slate-600">{share}%</td>
                        </tr>
                      );
                    })
                  )}
                </tbody>
              </table>
            </section>
          </div>
        )}

        {/* TAB 4: ALERTS & REPORT */}
        {activeTab === 'reports' && (
          <div className="space-y-6">
            {/* Live LeakMonitor Alerts */}
            <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-base font-semibold text-slate-800">
                  Active Leak &amp; Spike Alerts
                </h2>
                <span className="text-xs text-slate-500">
                  Background LeakMonitor scan: <strong>{data?.lastScanTime || '--:--:--'}</strong> |{' '}
                  Flagged: <strong>{alerts.length}</strong>
                </span>
              </div>

              {alerts.length === 0 ? (
                <p className="rounded-lg bg-emerald-50 px-4 py-3 text-sm text-emerald-700">
                  No anomalies detected. All units look normal.
                </p>
              ) : (
                <ul className="space-y-2">
                  {alerts.map((a) => (
                    <li
                      key={a.id}
                      className="rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-900"
                    >
                      <span className="font-bold">
                        [!] {a.id} ({a.type}, {a.ownerName})
                      </span>
                      <p className="mt-0.5 text-red-700">{a.reason}</p>
                    </li>
                  ))}
                </ul>
              )}
            </section>

            {/* Generic Report<T> & CSV Persistence */}
            <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs">
              <div className="mb-3 flex flex-wrap items-center gap-2">
                <button
                  onClick={() => handleGenerateReport().catch((err) => showErr(err.message))}
                  className="rounded-lg bg-slate-900 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-800 cursor-pointer"
                >
                  Generate Monthly Report
                </button>
                <button
                  onClick={handleDownloadReport}
                  disabled={!reportText}
                  className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-40 cursor-pointer"
                >
                  Export Report (.txt)
                </button>
                <a
                  href="/api/csv"
                  download="water-audit-data.csv"
                  className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50"
                >
                  Save CSV
                </a>
                <label className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer">
                  Load CSV
                  <input type="file" accept=".csv" onChange={handleUploadCsv} className="hidden" />
                </label>
              </div>

              <pre className="max-h-96 overflow-auto rounded-lg bg-slate-900 p-4 font-mono text-xs leading-relaxed text-slate-100">
                {reportText || 'Click "Generate Monthly Report" to render the Report<Unit> summary.'}
              </pre>
            </section>
          </div>
        )}
      </main>
    </div>
  );
}

function StatCard({ label, value, accent }) {
  return (
    <div className={`rounded-xl border border-slate-200 border-t-4 ${accent} bg-white p-4 shadow-xs`}>
      <p className="text-xs font-medium text-slate-500">{label}</p>
      <p className="mt-1 text-2xl font-bold text-slate-900">{value}</p>
    </div>
  );
}
