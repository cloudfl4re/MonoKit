import { useEffect, useState } from 'react';
import type { ConsoleApi } from '../types';
import { t } from '../strings';
import { FixtureTable } from './FixtureTable';
import { GroupPanel } from './GroupPanel';
import { Inspector } from './Inspector';
import { ScenePanel } from './ScenePanel';

export function ConsoleView({ api, demo = false, initialSelection = [] }: { api: ConsoleApi; demo?: boolean; initialSelection?: string[] }) {
  const [token, setToken] = useState('');
  const [ids, setIds] = useState<string[]>(initialSelection);
  const ready = api.status === 'ready';
  const state = api.snapshot;
  useEffect(() => {
    if (state) setIds(current => current.filter(id => state.fixtures.some(f => f.id === id)));
  }, [state]);
  return <>
    <header className="app-header">
      <div className="brand"><svg viewBox="0 0 28 28" aria-hidden="true"><path d="M5 23V5h18M5 14h13M12 23l11-11" /></svg><div><h1>{t.title}<span>{t.console}</span></h1><p>{t.version}</p></div></div>
      <div className="connection"><span className={`status-dot ${ready ? 'online' : ''}`} /><span>{demo ? t.demoStatus : ready ? t.connected : api.status === 'connecting' ? t.connecting : t.disconnected}</span>{ready && !demo && <button className="quiet" onClick={api.disconnect}>{t.disconnect}</button>}</div>
    </header>
    {demo && <div className="demo-banner"><strong>{t.demo}</strong><span>{t.demoHelp}</span></div>}
    <div className={`notice ${api.notice?.error ? 'error' : api.notice ? 'confirmed' : ''}`}>
      <span key={api.notice?.message || api.status} role={api.notice?.error ? 'alert' : 'status'}>
        {api.notice && !api.notice.error && <svg viewBox="0 0 16 16" aria-hidden="true"><path d="m3 8 3 3 7-7" /></svg>}
        {api.notice?.message || (ready ? t.readyHint : t.disconnected)}
      </span>
      <div className="notice-end">{state && <span>{state.fixtures.filter(f => f.state.enabled).length} / {state.fixtures.length} {t.fixturesUnit}{t.outputSummary}</span>}{api.notice && <button aria-label={t.close} onClick={api.dismiss}><svg viewBox="0 0 16 16" aria-hidden="true"><path d="m4 4 8 8m0-8-8 8" /></svg></button>}</div>
    </div>
    {!ready && <section className={`login ${state ? 'compact' : ''}`}><div><h2>{state ? t.reconnect : t.loginTitle}</h2><p>{t.loginHelp}</p></div><form onSubmit={e => { e.preventDefault(); api.connect(token.trim()); }}><label htmlFor="admin-token">{t.token}</label><div className="login-fields"><input id="admin-token" type="password" value={token} autoComplete="off" required minLength={32} maxLength={256} onChange={e => setToken(e.target.value)} /><button className="primary" disabled={api.status === 'connecting'}>{api.status === 'connecting' ? t.connecting : t.connect}</button></div><p className="hint">{t.tokenHelp}</p></form></section>}
    {ready && !state && <p className="loading" role="status">{t.waiting}</p>}
    {state && <main className="workspace">
      <GroupPanel groups={state.groups} fixtures={state.fixtures} ids={ids} select={setIds} send={api.send} disabled={!ready} />
      <div className="main-column">
        <FixtureTable fixtures={state.fixtures} ids={ids} select={setIds} />
        <ScenePanel scenes={state.scenes} send={api.send} disabled={!ready} />
        <section className="audience-panel"><h2>{t.audience}<span className="count">{state.clients.length}</span></h2>{state.clients.length ? <ul>{state.clients.map(client => <li key={client.id}><strong><span className={`status-dot ${client.connected ? 'online' : ''}`} />{client.name}</strong><span className={client.connected ? 'success-text' : 'secondary'}>{client.connected ? t.udpConnected : t.udpDisconnected}</span><span className="secondary">{t.subscribed} {client.fixtures}</span></li>)}</ul> : <p className="subtle-empty">{t.noAudience}</p>}</section>
      </div>
      <Inspector fixtures={state.fixtures} ids={ids} send={api.send} disabled={!ready} />
    </main>}
    <footer><span>{t.title} 1.1.0</span><span>{demo ? t.demoFooter : t.changesLive}</span></footer>
  </>;
}
