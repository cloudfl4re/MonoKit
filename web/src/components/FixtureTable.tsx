import { useState } from 'react';
import type { Fixture } from '../types';
import { t } from '../strings';

export function FixtureTable({ fixtures, ids, select }: { fixtures: Fixture[]; ids: string[]; select: (ids: string[]) => void }) {
  const [search, setSearch] = useState('');
  const shown = fixtures.filter(f => `${f.name} ${f.x} ${f.y} ${f.z}`.toLowerCase().includes(search.toLowerCase()));
  const allSelected = shown.length > 0 && shown.every(f => ids.includes(f.id));
  return <section className="fixture-section"><div className="section-heading"><h2>{t.fixtures}<span className="count">{fixtures.length}</span></h2><span className="secondary">{t.selected} {ids.length}</span></div>
    <div className="table-tools"><label className="search-field"><svg viewBox="0 0 16 16" aria-hidden="true"><circle cx="7" cy="7" r="4" /><path d="m10 10 3 3" /></svg><input type="search" aria-label={t.search} placeholder={t.search} value={search} onChange={e => setSearch(e.target.value)} /></label><button className="quiet" disabled={!ids.length} onClick={() => select([])}>{t.clearSelection}</button></div>
    {!fixtures.length ? <div className="empty"><h3>{t.noFixtures}</h3><p>{t.noFixturesHelp}</p><code>/give @s monokit:profile</code></div> : !shown.length ? <div className="empty"><h3>{t.noResults}</h3><p>{t.noResultsHelp}</p></div> : <div className="table-scroll"><table>
      <thead><tr><th className="check"><input type="checkbox" aria-label={t.selectAll} checked={allSelected} onChange={e => select(e.target.checked ? [...new Set([...ids, ...shown.map(f => f.id)])] : ids.filter(id => !shown.some(f => f.id === id)))} /></th><th>{t.name}</th><th>{t.kind}</th><th>{t.position}</th><th>{t.output}</th></tr></thead>
      <tbody>{shown.map(f => <tr key={f.id} className={ids.includes(f.id) ? 'selected' : ''}>
        <td className="check"><input aria-label={`${t.selected} ${f.name}`} type="checkbox" checked={ids.includes(f.id)} onChange={e => select(e.target.checked ? [...ids, f.id] : ids.filter(id => id !== f.id))} /></td>
        <td><button className="fixture-name" onClick={() => select([f.id])}>{f.name}</button><span className={`load-state ${f.loaded ? '' : 'muted'}`}>{f.loaded ? t.loaded : t.unloaded}</span></td>
        <td>{t.kinds[f.kind]}</td><td className="coordinates"><span>{f.x}, {f.y}, {f.z}</span><small>{f.dimension.replace('minecraft:', '')}</small></td>
        <td><div className={`output-cell ${f.state.enabled ? '' : 'muted'}`}><span className="output-meter" aria-hidden="true"><span style={{ backgroundColor: `#${f.state.color.toString(16).padStart(6, '0')}`, transform: `scaleX(${f.state.enabled ? f.state.intensity : 0})` }} /></span><span>{f.state.enabled ? `${Math.round(f.state.intensity * 100)}%` : t.disabledShort}</span></div></td>
      </tr>)}</tbody>
    </table></div>}
    {fixtures.length > 0 && <p className="table-caption">{t.selectionHint}</p>}
  </section>;
}
